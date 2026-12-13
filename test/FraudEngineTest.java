import com.fraud.*;
import com.model.CheckingAccount;
import com.model.FraudAlert;
import com.model.SavingsAccount;
import com.model.Transaction;
import com.model.TransactionType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class FraudEngineTest {

    public static void runAll() {
        System.out.println("\n=== Fraud Rule & Engine Tests ===");

        TestAssertions.runTest("LargeTransactionRule flags transactions >= $50,000 as HIGH", () -> {
            LargeTransactionRule rule = new LargeTransactionRule();
            SavingsAccount acc = new SavingsAccount("ACC1001", "alice", 60000.00);
            Transaction small = new Transaction(1, "ACC1001", TransactionType.DEPOSIT, 49999.99, 60000.00, "-");
            Transaction large = new Transaction(2, "ACC1001", TransactionType.DEPOSIT, 50000.00, 110000.00, "-");

            TestAssertions.assertFalse(rule.evaluate(small, acc, List.of()).isSuspicious(), "Below threshold should be clean");
            FraudRuleResult res = rule.evaluate(large, acc, List.of());
            TestAssertions.assertTrue(res.isSuspicious(), "At threshold should flag");
            TestAssertions.assertEquals(RiskLevel.HIGH, res.getRiskLevel(), "Large txn risk level");
        });

        TestAssertions.runTest("SpikeTransactionRule flags >5x historical average without self-skewing", () -> {
            SpikeTransactionRule rule = new SpikeTransactionRule();
            SavingsAccount acc = new SavingsAccount("ACC1001", "alice", 2000.00);
            LocalDateTime base = LocalDateTime.now().minusDays(5);
            List<Transaction> history = List.of(
                    new Transaction(1, "ACC1001", TransactionType.DEPOSIT, 100.00, 100.00, "-", base),
                    new Transaction(2, "ACC1001", TransactionType.DEPOSIT, 100.00, 200.00, "-", base.plusDays(1)),
                    new Transaction(3, "ACC1001", TransactionType.DEPOSIT, 100.00, 300.00, "-", base.plusDays(2))
            );
            Transaction normal = new Transaction(4, "ACC1001", TransactionType.DEPOSIT, 400.00, 700.00, "-", base.plusDays(3));
            Transaction spike = new Transaction(5, "ACC1001", TransactionType.DEPOSIT, 600.00, 1300.00, "-", base.plusDays(3));

            TestAssertions.assertFalse(rule.evaluate(normal, acc, history).isSuspicious(), "4x average should be clean");
            FraudRuleResult res = rule.evaluate(spike, acc, history);
            TestAssertions.assertTrue(res.isSuspicious(), "6x average should flag");
            TestAssertions.assertEquals(RiskLevel.MEDIUM, res.getRiskLevel(), "Spike risk level");
        });

        TestAssertions.runTest("RapidTransactionRule triggers CRITICAL on 4th transaction within 60s (even if caller passes current txn)", () -> {
            FraudDetectionEngine engine = new FraudDetectionEngine();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 1000.00);
            LocalDateTime now = LocalDateTime.now();

            List<Transaction> history = new ArrayList<>();
            history.add(new Transaction(1, "ACC1002", TransactionType.DEPOSIT, 100.00, 100.00, "-", now.minusSeconds(30)));
            history.add(new Transaction(2, "ACC1002", TransactionType.DEPOSIT, 100.00, 200.00, "-", now.minusSeconds(20)));

            // 3rd transaction should NOT trigger velocity violation
            Transaction third = new Transaction(3, "ACC1002", TransactionType.DEPOSIT, 100.00, 300.00, "-", now.minusSeconds(10));
            history.add(third);
            TestAssertions.assertNull(engine.analyze(third, acc, history), "3rd transaction should not trigger CRITICAL velocity alert");

            // 4th transaction within 60s MUST trigger CRITICAL velocity violation
            Transaction fourth = new Transaction(4, "ACC1002", TransactionType.DEPOSIT, 100.00, 400.00, "-", now);
            history.add(fourth);
            FraudAlert alert = engine.analyze(fourth, acc, history);
            TestAssertions.assertNotNull(alert, "4th rapid transaction must produce an alert");
            TestAssertions.assertEquals(RiskLevel.CRITICAL, alert.getRiskLevel(), "Velocity alert must be CRITICAL");
            TestAssertions.assertTrue(alert.getReason().contains("4 transactions"), "Reason should report 4 transactions");
        });

        TestAssertions.runTest("HighFrequencyRule flags 11th transaction on the same day", () -> {
            HighFrequencyRule rule = new HighFrequencyRule();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 1000.00);
            LocalDateTime dayStart = LocalDateTime.now().withHour(9).withMinute(0).withSecond(0);

            List<Transaction> history = new ArrayList<>();
            for (int i = 1; i <= 10; i++) {
                history.add(new Transaction(i, "ACC1002", TransactionType.DEPOSIT, 50.00, 50.00 * i, "-", dayStart.plusMinutes(i * 10L)));
            }
            Transaction eleventh = new Transaction(11, "ACC1002", TransactionType.DEPOSIT, 50.00, 550.00, "-", dayStart.plusHours(3));
            FraudRuleResult res = rule.evaluate(eleventh, acc, history);
            TestAssertions.assertTrue(res.isSuspicious(), "11th daily txn should trigger HighFrequencyRule");
            TestAssertions.assertEquals(RiskLevel.MEDIUM, res.getRiskLevel(), "HighFrequency risk level");
        });

        TestAssertions.runTest("ConsecutiveWithdrawalRule flags 3rd consecutive heavy drain and resets after deposit", () -> {
            ConsecutiveWithdrawalRule rule = new ConsecutiveWithdrawalRule();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 200.00);
            LocalDateTime t0 = LocalDateTime.now().minusHours(2);

            List<Transaction> history = List.of(
                    new Transaction(1, "ACC1002", TransactionType.WITHDRAWAL, 200.00, 800.00, "-", t0),
                    new Transaction(2, "ACC1002", TransactionType.WITHDRAWAL, 300.00, 500.00, "-", t0.plusMinutes(10))
            );
            Transaction thirdWithdrawal = new Transaction(3, "ACC1002", TransactionType.WITHDRAWAL, 300.00, 200.00, "-", t0.plusMinutes(20));
            FraudRuleResult flagged = rule.evaluate(thirdWithdrawal, acc, history);
            TestAssertions.assertTrue(flagged.isSuspicious(), "3rd consecutive heavy withdrawal should flag");
            TestAssertions.assertEquals(RiskLevel.HIGH, flagged.getRiskLevel(), "Consecutive drain risk level");

            List<Transaction> brokenStreak = List.of(
                    new Transaction(1, "ACC1002", TransactionType.WITHDRAWAL, 200.00, 800.00, "-", t0),
                    new Transaction(2, "ACC1002", TransactionType.DEPOSIT, 100.00, 900.00, "-", t0.plusMinutes(5)),
                    new Transaction(3, "ACC1002", TransactionType.WITHDRAWAL, 300.00, 600.00, "-", t0.plusMinutes(10))
            );
            TestAssertions.assertFalse(rule.evaluate(thirdWithdrawal, acc, brokenStreak).isSuspicious(),
                    "Deposit between withdrawals should break consecutive withdrawal streak");
        });
    }
}
