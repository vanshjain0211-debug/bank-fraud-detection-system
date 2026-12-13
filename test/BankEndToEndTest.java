import com.exception.*;
import com.fraud.RiskLevel;
import com.model.*;
import com.service.Bank;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class BankEndToEndTest {

    private static Path createTempDir() throws IOException {
        return Files.createTempDirectory("bank-fraud-e2e-");
    }

    private static void deleteDir(Path dir) {
        try {
            if (dir != null && Files.exists(dir)) {
                Files.walk(dir)
                        .sorted(Comparator.reverseOrder())
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (IOException ignored) {}
                        });
            }
        } catch (IOException ignored) {}
    }

    public static void runAll() {
        System.out.println("\n=== End-to-End Integration & Persistence Tests ===");

        TestAssertions.runTest("Registration, authentication, account creation, and transfers work end-to-end", () -> {
            Path dir = createTempDir();
            try {
                Bank bank = new Bank(dir.toString());
                User admin = bank.login("admin", "admin123");
                TestAssertions.assertTrue(admin instanceof Admin, "Default admin login must succeed");

                Customer alice = bank.registerCustomer("Alice Vance", "alicev", "pass1234");
                Customer bob = bank.registerCustomer("Bob Stone", "bobst", "pass1234");
                TestAssertions.assertEquals("CUS001", alice.getCustomerId(), "First customer ID");
                TestAssertions.assertEquals("CUS002", bob.getCustomerId(), "Second customer ID");

                TestAssertions.assertThrows(BankException.class,
                        () -> bank.registerCustomer("Duplicate", "alicev", "pass1234"), "Duplicate username rejected");
                TestAssertions.assertThrows(AuthenticationException.class,
                        () -> bank.login("alicev", "wrong"), "Wrong password rejected");

                Account aliceSavings = bank.openSavingsAccount(alice, 1000.00);
                Account bobChecking = bank.openCheckingAccount(bob, 200.00);

                bank.transfer(alice, aliceSavings.getAccountNumber(), bobChecking.getAccountNumber(), 250.00);
                TestAssertions.assertEquals(750.00, bank.getOwnedAccount(alice, aliceSavings.getAccountNumber()).getBalance(), 0.001, "Alice balance after transfer");
                TestAssertions.assertEquals(450.00, bank.getOwnedAccount(bob, bobChecking.getAccountNumber()).getBalance(), 0.001, "Bob balance after transfer");

                TestAssertions.assertThrows(InvalidTransactionException.class,
                        () -> bank.transfer(alice, aliceSavings.getAccountNumber(), aliceSavings.getAccountNumber(), 10.0),
                        "Self-transfer blocked");
                TestAssertions.assertThrows(ResourceNotFoundException.class,
                        () -> bank.transfer(alice, aliceSavings.getAccountNumber(), "ACC9999", 10.0),
                        "Missing destination blocked");
            } finally {
                deleteDir(dir);
            }
        });

        TestAssertions.runTest("Transfer to frozen/closed account does not debit source account", () -> {
            Path dir = createTempDir();
            try {
                Bank bank = new Bank(dir.toString());
                Customer alice = bank.registerCustomer("Alice", "alice1", "pass1234");
                Customer bob = bank.registerCustomer("Bob", "bob123", "pass1234");

                Account a1 = bank.openCheckingAccount(alice, 500.00);
                Account b1 = bank.openCheckingAccount(bob, 0.00);

                bank.freezeAccount(b1.getAccountNumber(), "Manual audit");
                TestAssertions.assertThrows(AccountFrozenException.class,
                        () -> bank.transfer(alice, a1.getAccountNumber(), b1.getAccountNumber(), 100.00),
                        "Transfer to frozen account rejected");
                TestAssertions.assertEquals(500.00, bank.getOwnedAccount(alice, a1.getAccountNumber()).getBalance(), 0.001,
                        "Source balance must remain intact after failed transfer");

                bank.unfreezeAccount(b1.getAccountNumber());
                bank.closeAccount(bob, b1.getAccountNumber());
                TestAssertions.assertThrows(InvalidTransactionException.class,
                        () -> bank.transfer(alice, a1.getAccountNumber(), b1.getAccountNumber(), 100.00),
                        "Transfer to closed account rejected");
                TestAssertions.assertEquals(500.00, bank.getOwnedAccount(alice, a1.getAccountNumber()).getBalance(), 0.001,
                        "Source balance must remain intact when destination is closed");
            } finally {
                deleteDir(dir);
            }
        });

        TestAssertions.runTest("Velocity burst auto-freezes account, Admin resolves & unfreezes, and alerts survive restart", () -> {
            Path dir = createTempDir();
            try {
                Bank bank1 = new Bank(dir.toString());
                Customer alice = bank1.registerCustomer("Alice", "alicev", "pass1234");
                Account acc = bank1.openCheckingAccount(alice, 1000.00); // txn 1

                bank1.deposit(alice, acc.getAccountNumber(), 100.00);  // txn 2
                bank1.deposit(alice, acc.getAccountNumber(), 100.00);  // txn 3
                bank1.withdraw(alice, acc.getAccountNumber(), 50.00);  // txn 4 -> triggers RapidTransactionRule CRITICAL

                Account frozenAcc = bank1.getOwnedAccount(alice, acc.getAccountNumber());
                TestAssertions.assertEquals(AccountStatus.FROZEN, frozenAcc.getStatus(), "Account must auto-freeze on CRITICAL velocity alert");
                TestAssertions.assertThrows(AccountFrozenException.class,
                        () -> bank1.deposit(alice, acc.getAccountNumber(), 25.00), "Frozen account blocks subsequent deposit");

                List<FraudAlert> pending = bank1.getPendingAlerts();
                TestAssertions.assertEquals(1, pending.size(), "One pending alert expected");
                TestAssertions.assertEquals(1, pending.get(0).getAlertId(), "First alert ID should be 1");

                // Restart simulation: instantiate new Bank against same directory
                Bank bank2 = new Bank(dir.toString());
                Customer aliceReloaded = (Customer) bank2.login("alicev", "pass1234");
                TestAssertions.assertEquals(AccountStatus.FROZEN,
                        bank2.getOwnedAccount(aliceReloaded, acc.getAccountNumber()).getStatus(),
                        "Frozen status must persist across restart");

                bank2.resolveAlert(1);
                bank2.unfreezeAccount(acc.getAccountNumber());
                TestAssertions.assertEquals(0, bank2.getPendingAlerts().size(), "Resolved alert leaves 0 pending");

                // Trigger another alert on a separate account (LargeTransactionRule -> HIGH, no auto-freeze) after restart
                Account acc2 = bank2.openCheckingAccount(aliceReloaded, 0.00);
                bank2.deposit(aliceReloaded, acc2.getAccountNumber(), 50000.00);
                TestAssertions.assertEquals(AccountStatus.ACTIVE,
                        bank2.getOwnedAccount(aliceReloaded, acc2.getAccountNumber()).getStatus(),
                        "HIGH risk alert must not auto-freeze account");

                List<FraudAlert> allAlerts = bank2.getAlerts();
                TestAssertions.assertEquals(2, allAlerts.size(), "Existing Alert #1 must be preserved and new Alert #2 appended");
                TestAssertions.assertEquals(1, allAlerts.get(0).getAlertId(), "Alert #1 preserved");
                TestAssertions.assertEquals(AlertStatus.RESOLVED, allAlerts.get(0).getStatus(), "Alert #1 status preserved");
                TestAssertions.assertEquals(2, allAlerts.get(1).getAlertId(), "New alert ID must increment to 2 across restarts");
                TestAssertions.assertEquals(RiskLevel.HIGH, allAlerts.get(1).getRiskLevel(), "Alert #2 should be HIGH risk");
            } finally {
                deleteDir(dir);
            }
        });

        TestAssertions.runTest("JDBC mode configuration resolves properties and reports missing driver cleanly", () -> {
            String prevUrl = System.getProperty("bank.db.url");
            try {
                System.setProperty("bank.db.url", "jdbc:mysql://127.0.0.1:3306/custom_bank");
                TestAssertions.assertEquals("jdbc:mysql://127.0.0.1:3306/custom_bank",
                        com.repository.DatabaseConnection.getUrl(), "System property overrides DB URL");
                TestAssertions.assertThrows(IllegalStateException.class,
                        () -> new Bank(com.repository.PersistenceMode.JDBC, "data"),
                        "JDBC startup without driver JAR throws clear IllegalStateException");
            } finally {
                if (prevUrl == null) {
                    System.clearProperty("bank.db.url");
                } else {
                    System.setProperty("bank.db.url", prevUrl);
                }
            }
        });

        TestAssertions.runTest("Savings interest, filtered history, analytics summary, and account closure work", () -> {
            Path dir = createTempDir();
            try {
                Bank bank = new Bank(dir.toString());
                Customer c = bank.registerCustomer("Clara", "clara1", "pass1234");
                Account sa = bank.openSavingsAccount(c, 1000.00);
                Account ca = bank.openCheckingAccount(c, 0.00);

                int credited = bank.applySavingsInterest();
                TestAssertions.assertEquals(1, credited, "1 savings account credited");
                TestAssertions.assertEquals(1035.00, bank.getOwnedAccount(c, sa.getAccountNumber()).getBalance(), 0.001, "3.5% interest applied");
                TestAssertions.assertEquals(1035.00, bank.getTotalCustomerBalance(c), 0.001, "Portfolio total balance");

                List<Transaction> interestTxns = bank.getFilteredHistory(c, sa.getAccountNumber(), TransactionType.INTEREST);
                TestAssertions.assertEquals(1, interestTxns.size(), "Filtered INTEREST history has 1 entry");

                // Cannot close non-zero balance account, can close $0 account
                TestAssertions.assertThrows(InvalidTransactionException.class,
                        () -> bank.closeAccount(c, sa.getAccountNumber()), "Non-zero account cannot close");
                bank.closeAccount(c, ca.getAccountNumber());
                TestAssertions.assertEquals(AccountStatus.CLOSED, bank.getOwnedAccount(c, ca.getAccountNumber()).getStatus(), "Zero-balance checking account closed");

                Map<RiskLevel, Long> summary = bank.getAlertRiskSummary();
                TestAssertions.assertEquals(0L, summary.get(RiskLevel.CRITICAL), "Risk summary initialized for all RiskLevels");
            } finally {
                deleteDir(dir);
            }
        });

        TestAssertions.runTest("Corrupted CSV lines are skipped gracefully without dropping valid records", () -> {
            Path dir = createTempDir();
            try {
                Files.writeString(dir.resolve("users.csv"),
                        "Admin,admin,admin123,System Admin,\nCORRUPTED_LINE\nCustomer,jdoe,pass123,Jane Doe,CUS001\n");
                Bank bank = new Bank(dir.toString());
                User jane = bank.login("jdoe", "pass123");
                TestAssertions.assertEquals("Jane Doe", jane.getName(), "Valid customer after malformed line must still load");
            } finally {
                deleteDir(dir);
            }
        });
    }
}
