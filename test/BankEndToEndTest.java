import com.Main;
import com.exception.*;
import com.fraud.RiskLevel;
import com.model.*;
import com.repository.DatabaseConnection;
import com.repository.JdbcFraudAlertRepository;
import com.repository.PersistenceMode;
import com.service.Bank;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.Statement;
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

    private static String runCli(Path dataDir, String scriptedInput) {
        InputStream origIn = System.in;
        PrintStream origOut = System.out;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            System.setIn(new ByteArrayInputStream(scriptedInput.getBytes(StandardCharsets.UTF_8)));
            System.setOut(new PrintStream(baos, true, StandardCharsets.UTF_8));
            Main.main(new String[]{"--data=" + dataDir.toString()});
        } finally {
            System.setIn(origIn);
            System.setOut(origOut);
        }
        return baos.toString(StandardCharsets.UTF_8);
    }

    private static String replaceDbName(String url, String newDbName) {
        int schemeIdx = url.indexOf("://");
        int slashIdx = url.indexOf('/', schemeIdx >= 0 ? schemeIdx + 3 : 0);
        if (slashIdx < 0) return url;
        int qIdx = url.indexOf('?', slashIdx);
        String query = qIdx >= 0 ? url.substring(qIdx) : "";
        return url.substring(0, slashIdx + 1) + (newDbName == null ? "" : newDbName) + query;
    }

    public static void runAll() {
        System.out.println("\n=== End-to-End Integration & Persistence Tests ===");

        TestAssertions.runTest("Registration (with/without profile), auth, accounts, and transfers work end-to-end", () -> {
            Path dir = createTempDir();
            try {
                Bank bank = new Bank(dir.toString());
                User admin = bank.login("admin", "admin123");
                TestAssertions.assertTrue(admin instanceof Admin, "Default admin login must succeed");

                Customer alice = bank.registerCustomer("Alice Vance", "alicev", "pass1234", 5000.00, 12000.00);
                Customer bob = bank.registerCustomer("Bob Stone", "bobst", "pass1234");
                TestAssertions.assertEquals("CUS001", alice.getCustomerId(), "First customer ID");
                TestAssertions.assertEquals("CUS002", bob.getCustomerId(), "Second customer ID");
                TestAssertions.assertEquals(5000.00, alice.getDeclaredMonthlyIncome(), 0.001, "Alice declared income");
                TestAssertions.assertEquals(0.0, bob.getDeclaredMonthlyIncome(), 0.001, "Bob default income is 0");

                TestAssertions.assertThrows(BankException.class,
                        () -> bank.registerCustomer("Duplicate", "alicev", "pass1234"), "Duplicate username rejected");
                TestAssertions.assertThrows(AuthenticationException.class,
                        () -> bank.login("alicev", "wrong"), "Wrong password rejected");

                Account aliceSavings = bank.openSavingsAccount(alice, 1000.00);
                Account bobChecking = bank.openCheckingAccount(bob, 200.00);

                bank.deposit(alice, aliceSavings.getAccountNumber(), 200.00);
                bank.withdraw(alice, aliceSavings.getAccountNumber(), 100.00);
                bank.transfer(alice, aliceSavings.getAccountNumber(), bobChecking.getAccountNumber(), 250.00);
                TestAssertions.assertEquals(850.00, bank.getOwnedAccount(alice, aliceSavings.getAccountNumber()).getBalance(), 0.001, "Alice balance after deposit/withdraw/transfer");
                TestAssertions.assertEquals(450.00, bank.getOwnedAccount(bob, bobChecking.getAccountNumber()).getBalance(), 0.001, "Bob balance after transfer");

                List<Transaction> aliceHist = bank.getHistory(alice, aliceSavings.getAccountNumber());
                List<Transaction> bobHist = bank.getHistory(bob, bobChecking.getAccountNumber());
                Transaction outTxn = aliceHist.stream().filter(t -> t.getType() == TransactionType.TRANSFER_OUT).findFirst().orElse(null);
                Transaction inTxn = bobHist.stream().filter(t -> t.getType() == TransactionType.TRANSFER_IN).findFirst().orElse(null);
                TestAssertions.assertNotNull(outTxn, "Sender TRANSFER_OUT recorded");
                TestAssertions.assertNotNull(inTxn, "Receiver TRANSFER_IN recorded");
                TestAssertions.assertEquals(bobChecking.getAccountNumber(), outTxn.getRelatedAccount(), "Receiver stored on TRANSFER_OUT");
                TestAssertions.assertEquals(aliceSavings.getAccountNumber(), inTxn.getRelatedAccount(), "Sender stored on TRANSFER_IN");

                TestAssertions.assertThrows(InsufficientFundsException.class,
                        () -> bank.withdraw(alice, aliceSavings.getAccountNumber(), 400.00),
                        "Savings min balance enforced");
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

        TestAssertions.runTest("Risk levels (MEDIUM/HIGH no freeze, CRITICAL freeze), Admin CRITICAL-only view, and restart persistence", () -> {
            Path dir = createTempDir();
            try {
                Bank bank1 = new Bank(dir.toString());
                Customer alice = bank1.registerCustomer("Alice", "alicev", "pass1234", 5000.00, 10000.00);
                Customer bob = bank1.registerCustomer("Bob", "bobv", "pass1234");
                Account acc = bank1.openCheckingAccount(alice, 150_000.00); // txn 1: >5x turnover -> HIGH, >3x income -> MEDIUM (combined HIGH, no freeze)
                Account dest = bank1.openCheckingAccount(bob, 0.00);

                TestAssertions.assertEquals(AccountStatus.ACTIVE, bank1.getOwnedAccount(alice, acc.getAccountNumber()).getStatus(),
                        "HIGH risk alert must not auto-freeze");

                // txn 2: First-Time Payee 50,000 (<80% of 150k) -> MEDIUM (+ Profile >3x income MEDIUM) -> no freeze
                bank1.transfer(alice, acc.getAccountNumber(), dest.getAccountNumber(), 50_000.00);
                TestAssertions.assertEquals(AccountStatus.ACTIVE, bank1.getOwnedAccount(alice, acc.getAccountNumber()).getStatus(),
                        "MEDIUM risk alert must not auto-freeze");

                // txns 3, 4, 5, 6 rapid -> 4th is HIGH (no freeze), 6th is CRITICAL (auto-freeze!)
                bank1.deposit(alice, acc.getAccountNumber(), 10.00); // txn 3
                bank1.deposit(alice, acc.getAccountNumber(), 10.00); // txn 4 -> Velocity HIGH
                TestAssertions.assertEquals(AccountStatus.ACTIVE, bank1.getOwnedAccount(alice, acc.getAccountNumber()).getStatus(),
                        "4th rapid txn is HIGH and must NOT auto-freeze");
                bank1.deposit(alice, acc.getAccountNumber(), 10.00); // txn 5
                bank1.withdraw(alice, acc.getAccountNumber(), 10.00); // txn 6 -> Velocity CRITICAL

                Account frozenAcc = bank1.getOwnedAccount(alice, acc.getAccountNumber());
                TestAssertions.assertEquals(AccountStatus.FROZEN, frozenAcc.getStatus(), "6th rapid txn must auto-freeze on CRITICAL");
                TestAssertions.assertThrows(AccountFrozenException.class,
                        () -> bank1.deposit(alice, acc.getAccountNumber(), 25.00), "Frozen account blocks subsequent deposit");

                // Check Admin Portal CLI displays ONLY CRITICAL alerts in options 1 & 2, while summary retains all levels
                String adminCliOut = runCli(dir, "3\nadmin\nadmin123\n1\n2\n8\n0\n0\n");
                TestAssertions.assertTrue(adminCliOut.contains("[CRITICAL]"), "Admin Portal must list CRITICAL alerts");
                TestAssertions.assertFalse(adminCliOut.contains("[HIGH]"), "Admin Portal All/Pending Alerts must hide HIGH alerts");
                TestAssertions.assertFalse(adminCliOut.contains("[MEDIUM]"), "Admin Portal All/Pending Alerts must hide MEDIUM alerts");
                TestAssertions.assertTrue(adminCliOut.contains("Total Alerts: " + bank1.getAlerts().size()), "Risk summary reports all stored alerts");

                // Restart simulation: verify profile, balances, transactions, combined alert reasons, and frozen status
                Bank bank2 = new Bank(dir.toString());
                Customer aliceReloaded = (Customer) bank2.login("alicev", "pass1234");
                TestAssertions.assertEquals(5000.00, aliceReloaded.getDeclaredMonthlyIncome(), 0.001, "Income survives restart");
                TestAssertions.assertEquals(10000.00, aliceReloaded.getExpectedMonthlyTurnover(), 0.001, "Turnover survives restart");
                TestAssertions.assertEquals(AccountStatus.FROZEN,
                        bank2.getOwnedAccount(aliceReloaded, acc.getAccountNumber()).getStatus(),
                        "Frozen status must persist across restart");
                TestAssertions.assertEquals(100_020.00,
                        bank2.getOwnedAccount(aliceReloaded, acc.getAccountNumber()).getBalance(), 0.001,
                        "Balance survives restart");

                List<FraudAlert> allBeforeResolve = bank2.getAlerts();
                TestAssertions.assertTrue(allBeforeResolve.get(0).getReason().contains("[Customer Profile vs Turnover Mismatch]"),
                        "Alert #1 reason survives restart");
                TestAssertions.assertTrue(allBeforeResolve.get(1).getReason().contains("; ["),
                        "Combined multi-rule alert reason with '; ' survives CSV restart");

                FraudAlert criticalAlert = allBeforeResolve.stream()
                        .filter(a -> a.getRiskLevel() == RiskLevel.CRITICAL).findFirst().orElse(null);
                TestAssertions.assertNotNull(criticalAlert, "CRITICAL alert present after restart");
                bank2.resolveAlert(criticalAlert.getAlertId());
                bank2.unfreezeAccount(acc.getAccountNumber());

                // Trigger one more alert after restart and confirm nextAlertId increments monotonically
                int expectedNextId = allBeforeResolve.stream().mapToInt(FraudAlert::getAlertId).max().orElse(0) + 1;
                Account acc2 = bank2.openCheckingAccount(aliceReloaded, 100_000.00);
                List<FraudAlert> allAfter = bank2.getAlerts();
                TestAssertions.assertEquals(expectedNextId, allAfter.get(allAfter.size() - 1).getAlertId(),
                        "Alert ID increments monotonically across restart");
                TestAssertions.assertEquals(AccountStatus.ACTIVE,
                        bank2.getOwnedAccount(aliceReloaded, acc2.getAccountNumber()).getStatus(),
                        "New HIGH alert does not freeze");
            } finally {
                deleteDir(dir);
            }
        });

        TestAssertions.runTest("Old data/ folder copy loads legacy CSV rows safely without modifying original data/", () -> {
            Path originalData = Paths.get("data");
            Path copyDir = createTempDir();
            try {
                byte[] origUsersBytes = Files.readAllBytes(originalData.resolve("users.csv"));
                byte[] origAlertsBytes = Files.readAllBytes(originalData.resolve("alerts.csv"));
                try (var stream = Files.list(originalData)) {
                    for (Path src : stream.toList()) {
                        if (Files.isRegularFile(src)) {
                            Files.copy(src, copyDir.resolve(src.getFileName()));
                        }
                    }
                }

                Bank bank = new Bank(copyDir.toString());
                Customer bob = (Customer) bank.login("bobsmith", "pass123");
                TestAssertions.assertEquals("CUS001", bob.getCustomerId(), "Bob customer ID loads from old CSV");
                TestAssertions.assertEquals(0.0, bob.getDeclaredMonthlyIncome(), 0.0001, "Old users.csv row defaults income to 0");
                TestAssertions.assertEquals(0.0, bob.getExpectedMonthlyTurnover(), 0.0001, "Old users.csv row defaults turnover to 0");
                TestAssertions.assertEquals(AccountStatus.FROZEN, bank.getOwnedAccount(bob, "ACC1001").getStatus(), "ACC1001 status loads");
                TestAssertions.assertEquals(AccountStatus.ACTIVE, bank.getOwnedAccount(bob, "ACC1002").getStatus(), "ACC1002 status loads");
                TestAssertions.assertEquals(1, bank.getAlerts().size(), "Existing alert loads");

                bank.updateCustomerProfile(bob, 6000.00, 15000.00);
                Bank reloaded = new Bank(copyDir.toString());
                Customer bobReloaded = (Customer) reloaded.login("bobsmith", "pass123");
                TestAssertions.assertEquals(6000.00, bobReloaded.getDeclaredMonthlyIncome(), 0.001, "Updated profile saves to copy");

                TestAssertions.assertEquals(origUsersBytes.length, Files.readAllBytes(originalData.resolve("users.csv")).length,
                        "Original data/users.csv must never be touched");
                TestAssertions.assertEquals(origAlertsBytes.length, Files.readAllBytes(originalData.resolve("alerts.csv")).length,
                        "Original data/alerts.csv must never be touched");
            } finally {
                deleteDir(copyDir);
            }
        });

        TestAssertions.runTest("CLI smoke tests: Structuring, First-Time Payee, Velocity 4 vs 6, and Money Mule 3 sources", () -> {
            Path dir = createTempDir();
            try {
                // Scenario 1: 3 deposits of 48,000 -> Structuring HIGH, account stays ACTIVE
                String s1 = "1\nStruct User\nstruct1\npass1234\n\n\n"
                        + "2\nstruct1\npass1234\n"
                        + "2\n48000\n"
                        + "4\nACC1001\n48000\n"
                        + "4\nACC1001\n48000\n"
                        + "0\n0\n";
                runCli(dir, s1);
                Bank b1 = new Bank(dir.toString());
                Customer c1 = (Customer) b1.login("struct1", "pass1234");
                TestAssertions.assertEquals(AccountStatus.ACTIVE, b1.getOwnedAccount(c1, "ACC1001").getStatus(), "Structuring HIGH does not freeze");
                TestAssertions.assertTrue(b1.getAlerts().stream().anyMatch(a -> a.getReason().contains("[Structuring / Smurfing]") && a.getRiskLevel() == RiskLevel.HIGH),
                        "Structuring alert created via CLI");
            } finally {
                deleteDir(dir);
            }

            // Scenario 2: Large transfer to brand-new payee -> First-Time Payee MEDIUM
            Path dir2 = createTempDir();
            try {
                String s2 = "1\nPayee Sender\nsender1\npass1234\n0\n0\n"
                        + "1\nPayee Receiver\nrecv1\npass1234\n0\n0\n"
                        + "2\nrecv1\npass1234\n2\n0\n0\n"
                        + "2\nsender1\npass1234\n2\n150000\n"
                        + "6\nACC1002\nACC1001\n55000\n"
                        + "0\n0\n";
                runCli(dir2, s2);
                Bank b2 = new Bank(dir2.toString());
                TestAssertions.assertTrue(b2.getAlerts().stream().anyMatch(a -> a.getReason().contains("[First-Time Payee High-Value Transfer]") && a.getRiskLevel() == RiskLevel.MEDIUM),
                        "First-Time Payee MEDIUM alert created via CLI");
            } finally {
                deleteDir(dir2);
            }

            // Scenario 3: Velocity 4 (HIGH, ACTIVE) then 6 (CRITICAL, FROZEN)
            Path dir3 = createTempDir();
            try {
                String fourRapid = "1\nVel User\nvel1\npass1234\n\n\n"
                        + "2\nvel1\npass1234\n"
                        + "2\n1000\n"
                        + "4\nACC1001\n100\n"
                        + "4\nACC1001\n100\n"
                        + "4\nACC1001\n100\n"
                        + "0\n0\n";
                runCli(dir3, fourRapid);
                Bank b3 = new Bank(dir3.toString());
                Customer cv = (Customer) b3.login("vel1", "pass1234");
                TestAssertions.assertEquals(AccountStatus.ACTIVE, b3.getOwnedAccount(cv, "ACC1001").getStatus(), "4 rapid txns -> HIGH (still ACTIVE)");
                TestAssertions.assertTrue(b3.getAlerts().stream().anyMatch(a -> a.getRiskLevel() == RiskLevel.HIGH && a.getReason().contains("[Rapid Transaction Velocity]")),
                        "4th rapid txn flagged HIGH");

                String twoMore = "2\nvel1\npass1234\n"
                        + "4\nACC1001\n100\n"
                        + "5\nACC1001\n50\n"
                        + "0\n0\n";
                String out6 = runCli(dir3, twoMore);
                TestAssertions.assertTrue(out6.contains("CRITICAL SECURITY ALERT"), "6th rapid txn triggers CRITICAL freeze banner");
                Bank b3After = new Bank(dir3.toString());
                Customer cvAfter = (Customer) b3After.login("vel1", "pass1234");
                TestAssertions.assertEquals(AccountStatus.FROZEN, b3After.getOwnedAccount(cvAfter, "ACC1001").getStatus(), "6 rapid txns -> CRITICAL (FROZEN)");
            } finally {
                deleteDir(dir3);
            }

            // Scenario 4: Money Mule from 3 distinct source accounts + fast 80% withdrawal -> CRITICAL freeze
            Path dir4 = createTempDir();
            try {
                String muleFlow = "1\nSrc One\nsrc1\npass1234\n0\n0\n"
                        + "1\nSrc Two\nsrc2\npass1234\n0\n0\n"
                        + "1\nSrc Three\nsrc3\npass1234\n0\n0\n"
                        + "1\nMule User\nmule1\npass1234\n0\n0\n"
                        + "2\nmule1\npass1234\n2\n0\n0\n" // ACC1001
                        + "2\nsrc1\npass1234\n2\n10000\n6\nACC1002\nACC1001\n5000\n0\n"
                        + "2\nsrc2\npass1234\n2\n10000\n6\nACC1003\nACC1001\n5000\n0\n"
                        + "2\nsrc3\npass1234\n2\n10000\n6\nACC1004\nACC1001\n5000\n0\n"
                        + "2\nmule1\npass1234\n5\nACC1001\n12000\n0\n"
                        + "0\n";
                String muleOut = runCli(dir4, muleFlow);
                TestAssertions.assertTrue(muleOut.contains("CRITICAL SECURITY ALERT"), "Money Mule 3-source outflow triggers CRITICAL freeze");
                Bank b4 = new Bank(dir4.toString());
                Customer mule = (Customer) b4.login("mule1", "pass1234");
                TestAssertions.assertEquals(AccountStatus.FROZEN, b4.getOwnedAccount(mule, "ACC1001").getStatus(), "Mule account auto-frozen");
                TestAssertions.assertTrue(b4.getAlerts().stream().anyMatch(a -> a.getRiskLevel() == RiskLevel.CRITICAL
                        && a.getReason().contains("[Money Mule / Rapid Fund Pass-Through]")), "Money Mule CRITICAL alert persisted");
            } finally {
                deleteDir(dir4);
            }

            // Scenario 5: Customer menu option 10 (Financial Profile view & update via CLI)
            Path dir5 = createTempDir();
            try {
                String profileFlow = "1\nProf User\nprof1\npass1234\n3000\n8000\n"
                        + "2\nprof1\npass1234\n"
                        + "10\ny\n6500\n\n"
                        + "10\nn\n"
                        + "0\n0\n";
                String profOut = runCli(dir5, profileFlow);
                TestAssertions.assertTrue(profOut.contains("Financial profile updated"), "Profile updated via option 10");
                Bank b5 = new Bank(dir5.toString());
                Customer prof = (Customer) b5.login("prof1", "pass1234");
                TestAssertions.assertEquals(6500.00, prof.getDeclaredMonthlyIncome(), 0.001, "Updated income persisted");
                TestAssertions.assertEquals(8000.00, prof.getExpectedMonthlyTurnover(), 0.001, "Blank kept existing turnover");
            } finally {
                deleteDir(dir5);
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

        TestAssertions.runTest("JDBC mode configuration resolves properties and reports missing driver cleanly", () -> {
            String prevUrl = System.getProperty("bank.db.url");
            String prevDriver = System.getProperty("bank.db.driver");
            try {
                System.setProperty("bank.db.url", "jdbc:mysql://127.0.0.1:3306/custom_bank");
                System.setProperty("bank.db.driver", "com.example.MissingDriver");
                TestAssertions.assertEquals("jdbc:mysql://127.0.0.1:3306/custom_bank",
                        DatabaseConnection.getUrl(), "System property overrides DB URL");
                TestAssertions.assertThrows(IllegalStateException.class,
                        () -> new Bank(PersistenceMode.JDBC, "data"),
                        "JDBC startup without driver JAR throws clear IllegalStateException");
            } finally {
                if (prevUrl == null) System.clearProperty("bank.db.url");
                else System.setProperty("bank.db.url", prevUrl);
                if (prevDriver == null) System.clearProperty("bank.db.driver");
                else System.setProperty("bank.db.driver", prevDriver);
            }
        });

        // Conditional live MySQL JDBC migration & persistence test against bank_db_test
        runConditionalJdbcTest();
    }

    private static void runConditionalJdbcTest() {
        String testName = "JDBC migration (old schema -> new columns/TEXT), profile, long combined alert, and restart on bank_db_test";
        String prevUrl = System.getProperty("bank.db.url");
        String baseUrl = DatabaseConnection.getUrl();
        String serverUrl = replaceDbName(baseUrl, "");
        String testDbUrl = replaceDbName(baseUrl, "bank_db_test");

        try {
            System.setProperty("bank.db.url", serverUrl);
            try (Connection conn = DatabaseConnection.getConnection(); Statement stmt = conn.createStatement()) {
                stmt.execute("CREATE DATABASE IF NOT EXISTS bank_db_test");
            }

            System.setProperty("bank.db.url", testDbUrl);
            TestAssertions.runTest(testName, () -> {
                try (Connection conn = DatabaseConnection.getConnection(); Statement stmt = conn.createStatement()) {
                    stmt.execute("DROP TABLE IF EXISTS fraud_alerts, transactions, accounts, users");
                    stmt.execute("CREATE TABLE users (username VARCHAR(64) PRIMARY KEY, password VARCHAR(255) NOT NULL, "
                            + "name VARCHAR(120) NOT NULL, role VARCHAR(32) NOT NULL, customer_id VARCHAR(32) NOT NULL DEFAULT '')");
                    stmt.execute("CREATE TABLE accounts (account_number VARCHAR(32) PRIMARY KEY, owner_username VARCHAR(64) NOT NULL, "
                            + "balance DOUBLE NOT NULL DEFAULT 0.0, status VARCHAR(24) NOT NULL, created_at VARCHAR(64) NOT NULL, "
                            + "account_type VARCHAR(24) NOT NULL, minimum_balance DOUBLE NOT NULL DEFAULT 0.0, "
                            + "interest_rate DOUBLE NOT NULL DEFAULT 0.0, overdraft_limit DOUBLE NOT NULL DEFAULT 0.0, "
                            + "CONSTRAINT fk_accounts_owner FOREIGN KEY (owner_username) REFERENCES users(username))");
                    stmt.execute("CREATE TABLE transactions (id INT PRIMARY KEY, account_number VARCHAR(32) NOT NULL, "
                            + "type VARCHAR(24) NOT NULL, amount DOUBLE NOT NULL, balance_after DOUBLE NOT NULL, "
                            + "related_account VARCHAR(64) NOT NULL, timestamp VARCHAR(64) NOT NULL, "
                            + "CONSTRAINT fk_transactions_account FOREIGN KEY (account_number) REFERENCES accounts(account_number))");
                    stmt.execute("CREATE TABLE fraud_alerts (alert_id INT PRIMARY KEY, account_number VARCHAR(32) NOT NULL, "
                            + "transaction_id INT NOT NULL, amount DOUBLE NOT NULL, reason VARCHAR(512) NOT NULL, "
                            + "risk_level VARCHAR(24) NOT NULL, status VARCHAR(24) NOT NULL, timestamp VARCHAR(64) NOT NULL, "
                            + "CONSTRAINT fk_alerts_account FOREIGN KEY (account_number) REFERENCES accounts(account_number), "
                            + "CONSTRAINT fk_alerts_txn FOREIGN KEY (transaction_id) REFERENCES transactions(id))");
                    stmt.execute("INSERT INTO users (username, password, name, role, customer_id) "
                            + "VALUES ('legacyuser', 'pass123', 'Legacy User', 'Customer', 'CUS001')");
                }

                Bank bank1 = new Bank(PersistenceMode.JDBC, "data");
                Customer legacy = (Customer) bank1.login("legacyuser", "pass123");
                TestAssertions.assertEquals(0.0, legacy.getDeclaredMonthlyIncome(), 0.0001, "Migrated legacy income defaults to 0");
                TestAssertions.assertEquals(0.0, legacy.getExpectedMonthlyTurnover(), 0.0001, "Migrated legacy turnover defaults to 0");

                Customer alice = bank1.registerCustomer("Alice JDBC", "alicejdbc", "pass1234", 5000.00, 10000.00);
                Account acc = bank1.openCheckingAccount(alice, 100_000.00);
                bank1.deposit(alice, acc.getAccountNumber(), 10.00);
                bank1.deposit(alice, acc.getAccountNumber(), 10.00);
                bank1.deposit(alice, acc.getAccountNumber(), 10.00);
                bank1.deposit(alice, acc.getAccountNumber(), 10.00);
                bank1.withdraw(alice, acc.getAccountNumber(), 10.00); // 6th rapid txn -> CRITICAL freeze

                // Verify > 512 char alert reason persists cleanly after MODIFY COLUMN reason TEXT migration
                String longReason = "[Spike Transaction] " + "A".repeat(600) + "; [Rapid Transaction Velocity] 6 txns";
                JdbcFraudAlertRepository alertRepo = new JdbcFraudAlertRepository();
                int longId = alertRepo.getNextId();
                alertRepo.save(new FraudAlert(longId, acc.getAccountNumber(), 1, 100_000.00, longReason, RiskLevel.CRITICAL));

                Bank bank2 = new Bank(PersistenceMode.JDBC, "data");
                Customer aliceReloaded = (Customer) bank2.login("alicejdbc", "pass1234");
                TestAssertions.assertEquals(5000.00, aliceReloaded.getDeclaredMonthlyIncome(), 0.001, "JDBC income persists");
                TestAssertions.assertEquals(10000.00, aliceReloaded.getExpectedMonthlyTurnover(), 0.001, "JDBC turnover persists");
                TestAssertions.assertEquals(AccountStatus.FROZEN,
                        bank2.getOwnedAccount(aliceReloaded, acc.getAccountNumber()).getStatus(), "JDBC frozen status persists");
                FraudAlert reloadedLong = bank2.getAlerts().stream().filter(a -> a.getAlertId() == longId).findFirst().orElse(null);
                TestAssertions.assertNotNull(reloadedLong, "Long reason alert persists in JDBC");
                TestAssertions.assertEquals(longReason, reloadedLong.getReason(), "Long combined reason (>512 chars) persists untruncated");
            });
        } catch (Throwable t) {
            TestAssertions.skipTest(testName, "MySQL unreachable or not configured (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
        } finally {
            if (prevUrl == null) System.clearProperty("bank.db.url");
            else System.setProperty("bank.db.url", prevUrl);
        }
    }
}
