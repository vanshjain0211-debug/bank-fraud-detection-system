import com.exception.AccountFrozenException;
import com.exception.BankException;
import com.exception.InsufficientFundsException;
import com.exception.InvalidTransactionException;
import com.model.AccountStatus;
import com.model.CheckingAccount;
import com.model.SavingsAccount;
import com.util.ValidationUtil;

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
    }
}
