import com.exception.AccountFrozenException;
import com.exception.BankException;
import com.exception.InsufficientFundsException;
import com.exception.InvalidTransactionException;
import com.fraud.RiskLevel;
import com.model.AccountStatus;
import com.model.AlertStatus;
import com.model.CheckingAccount;
import com.model.Customer;
import com.model.FraudAlert;
import com.model.SavingsAccount;
import com.repository.FileFraudAlertRepository;
import com.repository.FileUserRepository;
import com.util.ValidationUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

public class DomainAndValidationTest {

    public static void runAll() {
        System.out.println("\n=== Domain & Validation Tests ===");

        TestAssertions.runTest("ValidationUtil rejects NaN, Infinity, zero, and negative amounts", () -> {
            TestAssertions.assertThrows(InvalidTransactionException.class,
                    () -> ValidationUtil.validatePositiveAmount(Double.NaN, "Deposit"), "NaN must fail");
            TestAssertions.assertThrows(InvalidTransactionException.class,
                    () -> ValidationUtil.validatePositiveAmount(Double.POSITIVE_INFINITY, "Deposit"), "Infinity must fail");
            TestAssertions.assertThrows(InvalidTransactionException.class,
                    () -> ValidationUtil.validatePositiveAmount(0.0, "Deposit"), "Zero must fail");
            TestAssertions.assertThrows(InvalidTransactionException.class,
                    () -> ValidationUtil.validatePositiveAmount(-50.0, "Deposit"), "Negative must fail");
            TestAssertions.assertThrows(InvalidTransactionException.class,
                    () -> ValidationUtil.validateNonNegativeAmount(-0.01, "Initial deposit"), "Negative non-negative check must fail");
            TestAssertions.assertThrows(InvalidTransactionException.class,
                    () -> ValidationUtil.validateNonNegativeAmount(Double.NaN, "Income"), "NaN non-negative check must fail");
            ValidationUtil.validateNonNegativeAmount(0.0, "Initial deposit");
        });

        TestAssertions.runTest("ValidationUtil rejects malformed credentials and names", () -> {
            TestAssertions.assertThrows(BankException.class,
                    () -> ValidationUtil.validateCredentials("ab", "pass123"), "Short username must fail");
            TestAssertions.assertThrows(BankException.class,
                    () -> ValidationUtil.validateCredentials("bob smith", "pass123"), "Username with space must fail");
            TestAssertions.assertThrows(BankException.class,
                    () -> ValidationUtil.validateCredentials("bob,smith", "pass123"), "Username with comma must fail");
            TestAssertions.assertThrows(BankException.class,
                    () -> ValidationUtil.validateCredentials("bobsmith", "   "), "Whitespace password must fail");
            TestAssertions.assertThrows(BankException.class,
                    () -> ValidationUtil.validateName("   "), "Blank name must fail");
            ValidationUtil.validateCredentials("alice_01", "secret");
        });

        TestAssertions.runTest("SavingsAccount enforces $500 minimum balance and credits interest", () -> {
            SavingsAccount sa = new SavingsAccount("ACC1001", "alice", 1000.00);
            TestAssertions.assertThrows(InsufficientFundsException.class,
                    () -> sa.withdraw(501.00), "Dropping below $500 min balance must fail");
            sa.withdraw(500.00);
            TestAssertions.assertEquals(500.00, sa.getBalance(), 0.001, "Balance should be $500");

            double interest = sa.applyAnnualInterest();
            TestAssertions.assertEquals(17.50, interest, 0.001, "3.5% of $500 is $17.50");
            TestAssertions.assertEquals(517.50, sa.getBalance(), 0.001, "Interest should be added to balance");

            SavingsAccount floatCheck = new SavingsAccount("ACC1009", "alice", 500.10);
            floatCheck.withdraw(0.10);
            TestAssertions.assertEquals(500.00, floatCheck.getBalance(), 0.0001, "Cent rounding prevents binary float drift");
        });

        TestAssertions.runTest("CheckingAccount permits up to $1000 overdraft and rejects beyond", () -> {
            CheckingAccount ca = new CheckingAccount("ACC1002", "alice", 500.00);
            ca.withdraw(1500.00);
            TestAssertions.assertEquals(-1000.00, ca.getBalance(), 0.001, "Overdraft up to -$1000 allowed");
            TestAssertions.assertThrows(InsufficientFundsException.class,
                    () -> ca.withdraw(0.01), "Exceeding overdraft limit must throw");
        });

        TestAssertions.runTest("Account enforces FROZEN and CLOSED status restrictions", () -> {
            SavingsAccount sa = new SavingsAccount("ACC1003", "alice", 1000.00);
            sa.setStatus(AccountStatus.FROZEN);
            TestAssertions.assertThrows(AccountFrozenException.class, () -> sa.deposit(100), "Frozen deposit blocked");
            TestAssertions.assertThrows(AccountFrozenException.class, () -> sa.withdraw(100), "Frozen withdraw blocked");

            sa.setStatus(AccountStatus.CLOSED);
            TestAssertions.assertThrows(InvalidTransactionException.class, () -> sa.deposit(100), "Closed deposit blocked");
            TestAssertions.assertThrows(InvalidTransactionException.class, () -> sa.withdraw(100), "Closed withdraw blocked");
        });

        TestAssertions.runTest("Customer profile defaults and CSV round-trip escaping preserve semicolons, commas, percents, and newlines", () -> {
            Customer defaultCust = new Customer("CUS001", "Alice", "alice1", "pass123");
            TestAssertions.assertEquals(0.0, defaultCust.getDeclaredMonthlyIncome(), 0.0001, "Default income is 0");
            TestAssertions.assertEquals(0.0, defaultCust.getExpectedMonthlyTurnover(), 0.0001, "Default turnover is 0");

            Path dir = Files.createTempDirectory("bank-domain-csv-");
            try {
                Path usersFile = dir.resolve("users.csv");
                Files.writeString(usersFile, "Admin,admin,admin123,System Admin,\nCustomer,legacy,pass123,Legacy User,CUS009\n");
                FileUserRepository userRepo = new FileUserRepository(usersFile.toString());
                Customer legacy = (Customer) userRepo.findByUsername("legacy");
                TestAssertions.assertNotNull(legacy, "Legacy user row must load");
                TestAssertions.assertEquals(0.0, legacy.getDeclaredMonthlyIncome(), 0.0001, "Legacy row income defaults to 0");
                TestAssertions.assertEquals(0.0, legacy.getExpectedMonthlyTurnover(), 0.0001, "Legacy row turnover defaults to 0");

                userRepo.save(new Customer("CUS010", "Priya", "priya1", "pass123", 4500.50, 12000.75));
                FileUserRepository reloadedUsers = new FileUserRepository(usersFile.toString());
                Customer priya = (Customer) reloadedUsers.findByUsername("priya1");
                TestAssertions.assertEquals(4500.50, priya.getDeclaredMonthlyIncome(), 0.001, "Income persists in CSV");
                TestAssertions.assertEquals(12000.75, priya.getExpectedMonthlyTurnover(), 0.001, "Turnover persists in CSV");

                String complexReason = "[Spike Transaction] Amount ($60,000.00) > 10x; [Money Mule] 80% pass-through\nNote: %2C check";
                Path alertsFile = dir.resolve("alerts.csv");
                FileFraudAlertRepository alertRepo = new FileFraudAlertRepository(alertsFile.toString());
                alertRepo.save(new FraudAlert(1, "ACC1001", 7, 60000.00, complexReason, RiskLevel.CRITICAL,
                        AlertStatus.PENDING, LocalDateTime.of(2026, 12, 14, 10, 0, 0)));

                FileFraudAlertRepository reloadedAlerts = new FileFraudAlertRepository(alertsFile.toString());
                FraudAlert loaded = reloadedAlerts.findById(1);
                TestAssertions.assertNotNull(loaded, "Alert must reload");
                TestAssertions.assertEquals(complexReason, loaded.getReason(), "Combined alert reason must round-trip cleanly");
            } finally {
                Files.deleteIfExists(dir.resolve("users.csv"));
                Files.deleteIfExists(dir.resolve("alerts.csv"));
                Files.deleteIfExists(dir);
            }
        });
    }
}
