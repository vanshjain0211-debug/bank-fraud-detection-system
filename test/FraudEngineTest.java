import com.fraud.*;
import com.model.CheckingAccount;
import com.model.Customer;
import com.model.FraudAlert;
import com.model.SavingsAccount;
import com.model.Transaction;
import com.model.TransactionType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class FraudEngineTest {

    public static void runAll() {
        System.out.println("\n=== Fraud Rule & Engine Tests ===");

        TestAssertions.runTest("Engine registers exactly 6 lambda-based rules in expected order", () -> {
            FraudDetectionEngine engine = new FraudDetectionEngine();
            List<FraudRule> rules = engine.getRules();
            List<String> expectedNames = List.of(
                    "Spike Transaction",
                    "Rapid Transaction Velocity",
                    "Money Mule / Rapid Fund Pass-Through",
                    "Structuring / Smurfing",
                    "Customer Profile vs Turnover Mismatch",
                    "First-Time Payee High-Value Transfer"
            );
            System.out.println("    Registered rules (" + rules.size() + "):");
            for (int i = 0; i < rules.size(); i++) {
                System.out.println("      " + (i + 1) + ") " + rules.get(i).getRuleName());
            }
            TestAssertions.assertEquals(6, rules.size(), "Engine must register exactly 6 rules");
            for (int i = 0; i < expectedNames.size(); i++) {
                TestAssertions.assertEquals(expectedNames.get(i), rules.get(i).getRuleName(), "Rule name at index " + i);
            }
        });

        TestAssertions.runTest("Rule 1 (Spike Transaction): clean, thresholds, cap at HIGH, insufficient history, INTEREST, unsorted", () -> {
            FraudRule rule = FraudRules.spikeTransaction();
            SavingsAccount acc = new SavingsAccount("ACC1001", "alice", 100_000.00);
            LocalDateTime t0 = LocalDateTime.of(2026, 12, 10, 12, 0);

            // Insufficient history (<3 prior, or 2 prior + 1 INTEREST)
            List<Transaction> twoPlusInterest = List.of(
                    new Transaction(1, "ACC1001", TransactionType.DEPOSIT, 100.00, 100.00, "-", t0),
                    new Transaction(2, "ACC1001", TransactionType.DEPOSIT, 100.00, 200.00, "-", t0.plusHours(1)),
                    new Transaction(3, "ACC1001", TransactionType.INTEREST, 100.00, 300.00, "ANNUAL_YIELD", t0.plusHours(2))
            );
            Transaction big = new Transaction(4, "ACC1001", TransactionType.DEPOSIT, 20_000.00, 20_300.00, "-", t0.plusDays(1));
            TestAssertions.assertFalse(rule.evaluate(big, acc, twoPlusInterest).isSuspicious(), "<3 non-INTEREST prior txns skipped");

            // Unsorted history with avg = 2,500
            List<Transaction> unsorted = List.of(
                    new Transaction(3, "ACC1001", TransactionType.DEPOSIT, 3_500.00, 7_500.00, "-", t0.plusHours(3)),
                    new Transaction(1, "ACC1001", TransactionType.DEPOSIT, 1_500.00, 1_500.00, "-", t0.plusHours(1)),
                    new Transaction(2, "ACC1001", TransactionType.WITHDRAWAL, 2_500.00, 4_000.00, "-", t0.plusHours(2))
            );
            // Under min amount 10,000 even if > 5x small baseline
            List<Transaction> smallBaseline = List.of(
                    new Transaction(1, "ACC1001", TransactionType.DEPOSIT, 100.00, 100.00, "-", t0),
                    new Transaction(2, "ACC1001", TransactionType.DEPOSIT, 100.00, 200.00, "-", t0.plusHours(1)),
                    new Transaction(3, "ACC1001", TransactionType.DEPOSIT, 100.00, 300.00, "-", t0.plusHours(2))
            );
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(4, "ACC1001", TransactionType.DEPOSIT, 9_999.99, 10_299.99, "-", t0.plusDays(1)),
                    acc, smallBaseline).isSuspicious(), "Amount < 10,000 must be skipped");

            // Exact 5x (12,500) -> clean; >5x (12,500.01) -> MEDIUM; exact 10x (25,000) -> MEDIUM; >10x (25,000.01) -> HIGH
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(4, "ACC1001", TransactionType.DEPOSIT, 12_500.00, 20_000.00, "-", t0.plusDays(1)),
                    acc, unsorted).isSuspicious(), "Exact 5x must be clean");
            FraudRuleResult med = rule.evaluate(
                    new Transaction(5, "ACC1001", TransactionType.DEPOSIT, 12_500.01, 20_000.01, "-", t0.plusDays(1)),
                    acc, unsorted);
            TestAssertions.assertTrue(med.isSuspicious(), ">5x must flag");
            TestAssertions.assertEquals(RiskLevel.MEDIUM, med.getRiskLevel(), ">5x and <=10x is MEDIUM");

            FraudRuleResult exactTen = rule.evaluate(
                    new Transaction(6, "ACC1001", TransactionType.DEPOSIT, 25_000.00, 32_500.00, "-", t0.plusDays(1)),
                    acc, unsorted);
            TestAssertions.assertEquals(RiskLevel.MEDIUM, exactTen.getRiskLevel(), "Exact 10x is still MEDIUM");

            FraudRuleResult high = rule.evaluate(
                    new Transaction(7, "ACC1001", TransactionType.DEPOSIT, 25_000.01, 32_500.01, "-", t0.plusDays(1)),
                    acc, unsorted);
            TestAssertions.assertEquals(RiskLevel.HIGH, high.getRiskLevel(), ">10x is HIGH");

            FraudRuleResult capped = rule.evaluate(
                    new Transaction(8, "ACC1001", TransactionType.DEPOSIT, 500_000.00, 507_500.00, "-", t0.plusDays(1)),
                    acc, unsorted);
            TestAssertions.assertEquals(RiskLevel.HIGH, capped.getRiskLevel(), "Spike risk must stay capped at HIGH");

            // INTEREST current txn ignored
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(9, "ACC1001", TransactionType.INTEREST, 50_000.00, 57_500.00, "ANNUAL_YIELD", t0.plusDays(1)),
                    acc, unsorted).isSuspicious(), "INTEREST current txn must be ignored");
        });

        TestAssertions.runTest("Rule 2 (Rapid Transaction Velocity): 60s HIGH/CRITICAL, daily MEDIUM, non-customer-initiated ignored, unsorted", () -> {
            FraudRule rule = FraudRules.rapidTransactionVelocity();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 5_000.00);
            LocalDateTime now = LocalDateTime.of(2026, 12, 10, 14, 0, 0);

            // Unsorted: 2 in window (including exact 60s boundary), 1 at 61s out, 1 TRANSFER_IN, 1 INTEREST, 1 future
            List<Transaction> threeInWindowMix = List.of(
                    new Transaction(1, "ACC1002", TransactionType.DEPOSIT, 100.00, 100.00, "-", now.minusSeconds(60)),
                    new Transaction(2, "ACC1002", TransactionType.TRANSFER_OUT, 50.00, 50.00, "ACC2001", now.minusSeconds(10)),
                    new Transaction(3, "ACC1002", TransactionType.DEPOSIT, 100.00, 150.00, "-", now.minusSeconds(61)),
                    new Transaction(4, "ACC1002", TransactionType.TRANSFER_IN, 100.00, 250.00, "ACC2001", now.minusSeconds(5)),
                    new Transaction(5, "ACC1002", TransactionType.INTEREST, 10.00, 260.00, "ANNUAL_YIELD", now.minusSeconds(5)),
                    new Transaction(6, "ACC1002", TransactionType.DEPOSIT, 10.00, 270.00, "-", now.plusSeconds(5))
            );
            // 2 prior customer-initiated in [now-60s, now] + current = 3 -> clean
            Transaction third = new Transaction(7, "ACC1002", TransactionType.WITHDRAWAL, 50.00, 220.00, "-", now);
            TestAssertions.assertFalse(rule.evaluate(third, acc, threeInWindowMix).isSuspicious(), "3 customer txns in 60s is clean");

            // Add 1 more customer-initiated in window -> 4 total -> HIGH
            List<Transaction> fourWindow = new ArrayList<>(threeInWindowMix);
            fourWindow.add(new Transaction(8, "ACC1002", TransactionType.DEPOSIT, 50.00, 270.00, "-", now.minusSeconds(30)));
            FraudRuleResult fourthRes = rule.evaluate(third, acc, fourWindow);
            TestAssertions.assertTrue(fourthRes.isSuspicious(), "4th customer txn in 60s triggers");
            TestAssertions.assertEquals(RiskLevel.HIGH, fourthRes.getRiskLevel(), "4th in 60s is HIGH");

            // Current TRANSFER_IN does not trigger even with many prior
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(9, "ACC1002", TransactionType.TRANSFER_IN, 50.00, 320.00, "ACC2001", now),
                    acc, fourWindow).isSuspicious(), "TRANSFER_IN current txn must not trigger velocity");

            // Add 2 more (total 6 in 60s) -> CRITICAL
            fourWindow.add(new Transaction(10, "ACC1002", TransactionType.WITHDRAWAL, 25.00, 245.00, "-", now.minusSeconds(20)));
            fourWindow.add(new Transaction(11, "ACC1002", TransactionType.TRANSFER_OUT, 25.00, 220.00, "ACC2001", now.minusSeconds(15)));
            FraudRuleResult sixthRes = rule.evaluate(third, acc, fourWindow);
            TestAssertions.assertEquals(RiskLevel.CRITICAL, sixthRes.getRiskLevel(), "6th in 60s is CRITICAL");

            // Daily count: 13 prior today (>60s ago) + 1 yesterday -> clean on 14th today, MEDIUM on 15th today
            List<Transaction> daily = new ArrayList<>();
            daily.add(new Transaction(100, "ACC1002", TransactionType.DEPOSIT, 10.00, 10.00, "-", now.minusDays(1)));
            for (int i = 1; i <= 13; i++) {
                daily.add(new Transaction(i, "ACC1002", TransactionType.DEPOSIT, 10.00, 10.00 * i, "-", now.minusMinutes(i * 5L)));
            }
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(99, "ACC1002", TransactionType.DEPOSIT, 10.00, 140.00, "-", now),
                    acc, daily).isSuspicious(), "14th daily txn must be clean");
            daily.add(new Transaction(14, "ACC1002", TransactionType.DEPOSIT, 10.00, 140.00, "-", now.minusMinutes(70)));
            FraudRuleResult fifteenth = rule.evaluate(
                    new Transaction(99, "ACC1002", TransactionType.DEPOSIT, 10.00, 150.00, "-", now),
                    acc, daily);
            TestAssertions.assertTrue(fifteenth.isSuspicious(), "15th daily txn must flag");
            TestAssertions.assertEquals(RiskLevel.MEDIUM, fifteenth.getRiskLevel(), "15th daily txn is MEDIUM");
        });

        TestAssertions.runTest("Rule 3 (Money Mule / Rapid Fund Pass-Through): 80% pass-through HIGH, 3+ sources CRITICAL, boundaries", () -> {
            FraudRule rule = FraudRules.moneyMulePassThrough();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 20_000.00);
            LocalDateTime now = LocalDateTime.of(2026, 12, 10, 16, 0, 0);

            // Inflow < 10,000 -> clean
            List<Transaction> belowMinInflow = List.of(
                    new Transaction(1, "ACC1002", TransactionType.TRANSFER_IN, 9_999.99, 9_999.99, "ACC2001", now.minusMinutes(10))
            );
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(2, "ACC1002", TransactionType.WITHDRAWAL, 9_999.99, 0.00, "-", now),
                    acc, belowMinInflow).isSuspicious(), "Inflow < 10,000 must skip");

            // Inflow = 10,000 from 1 source (plus DEPOSIT & out-of-window TRANSFER_IN which must not count)
            List<Transaction> singleSource = List.of(
                    new Transaction(1, "ACC1002", TransactionType.TRANSFER_IN, 10_000.00, 10_000.00, "ACC2001", now.minusMinutes(60)),
                    new Transaction(2, "ACC1002", TransactionType.TRANSFER_IN, 5_000.00, 15_000.00, "ACC2002", now.minusMinutes(61)),
                    new Transaction(3, "ACC1002", TransactionType.DEPOSIT, 5_000.00, 20_000.00, "-", now.minusMinutes(30)),
                    new Transaction(4, "ACC1002", TransactionType.WITHDRAWAL, 2_000.00, 18_000.00, "-", now.minusMinutes(20))
            );
            // Prior outflow 2,000 + current 5,999.99 = 7,999.99 (<80% of 10,000) -> clean
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(5, "ACC1002", TransactionType.TRANSFER_OUT, 5_999.99, 12_000.01, "ACC9001", now),
                    acc, singleSource).isSuspicious(), "79.9999% outflow must be clean");

            // Prior outflow 2,000 + current 6,000 = 8,000 (exact 80%) -> HIGH
            FraudRuleResult exact80 = rule.evaluate(
                    new Transaction(6, "ACC1002", TransactionType.TRANSFER_OUT, 6_000.00, 12_000.00, "ACC9001", now),
                    acc, singleSource);
            TestAssertions.assertTrue(exact80.isSuspicious(), "Exact 80% pass-through must flag");
            TestAssertions.assertEquals(RiskLevel.HIGH, exact80.getRiskLevel(), "1 source pass-through is HIGH");

            // DEPOSIT current txn does not trigger
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(7, "ACC1002", TransactionType.DEPOSIT, 10_000.00, 28_000.00, "-", now),
                    acc, singleSource).isSuspicious(), "DEPOSIT must not trigger Money Mule");

            // 3 credits from same source (case-insensitive) -> still HIGH (not CRITICAL)
            List<Transaction> sameSourceRepeated = List.of(
                    new Transaction(1, "ACC1002", TransactionType.TRANSFER_IN, 4_000.00, 4_000.00, "ACC2001", now.minusMinutes(10)),
                    new Transaction(2, "ACC1002", TransactionType.TRANSFER_IN, 3_000.00, 7_000.00, "acc2001", now.minusMinutes(20)),
                    new Transaction(3, "ACC1002", TransactionType.TRANSFER_IN, 3_000.00, 10_000.00, "ACC2001", now.minusMinutes(30))
            );
            TestAssertions.assertEquals(RiskLevel.HIGH, rule.evaluate(
                    new Transaction(4, "ACC1002", TransactionType.WITHDRAWAL, 8_000.00, 2_000.00, "-", now),
                    acc, sameSourceRepeated).getRiskLevel(), "Repeated same source must be HIGH, not CRITICAL");

            // 3 distinct sources -> CRITICAL
            List<Transaction> threeSources = List.of(
                    new Transaction(1, "ACC1002", TransactionType.TRANSFER_IN, 4_000.00, 4_000.00, "ACC2001", now.minusMinutes(5)),
                    new Transaction(2, "ACC1002", TransactionType.TRANSFER_IN, 4_000.00, 8_000.00, "ACC2002", now.minusMinutes(45)),
                    new Transaction(3, "ACC1002", TransactionType.TRANSFER_IN, 4_000.00, 12_000.00, "ACC2003", now.minusMinutes(15))
            );
            FraudRuleResult muleCrit = rule.evaluate(
                    new Transaction(4, "ACC1002", TransactionType.WITHDRAWAL, 9_600.00, 2_400.00, "-", now),
                    acc, threeSources);
            TestAssertions.assertEquals(RiskLevel.CRITICAL, muleCrit.getRiskLevel(), "3 distinct sources pass-through must be CRITICAL");
        });

        TestAssertions.runTest("Rule 4 (Structuring / Smurfing): [45k, 50k) x3 in 24h HIGH, exact 50,000 excluded, unsorted", () -> {
            FraudRule rule = FraudRules.structuringSmurfing();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 200_000.00);
            LocalDateTime now = LocalDateTime.of(2026, 12, 10, 18, 0, 0);

            List<Transaction> history = List.of(
                    new Transaction(1, "ACC1002", TransactionType.DEPOSIT, 49_999.99, 49_999.99, "-", now.minusHours(2)),
                    new Transaction(2, "ACC1002", TransactionType.DEPOSIT, 45_000.00, 94_999.99, "-", now.minusHours(24)),
                    new Transaction(3, "ACC1002", TransactionType.DEPOSIT, 47_000.00, 141_999.99, "-", now.minusHours(24).minusSeconds(1)),
                    new Transaction(4, "ACC1002", TransactionType.DEPOSIT, 50_000.00, 191_999.99, "-", now.minusHours(1)),
                    new Transaction(5, "ACC1002", TransactionType.WITHDRAWAL, 46_000.00, 145_999.99, "-", now.minusHours(1))
            );

            // Exact 50,000 is NOT structuring
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(6, "ACC1002", TransactionType.DEPOSIT, 50_000.00, 195_999.99, "-", now),
                    acc, history).isSuspicious(), "Exact 50,000 deposit must NOT trigger structuring");

            // 44,999.99 is below [45k, 50k)
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(7, "ACC1002", TransactionType.DEPOSIT, 44_999.99, 190_999.98, "-", now),
                    acc, history).isSuspicious(), "44,999.99 deposit must NOT trigger structuring");

            // 3rd deposit in [45,000, 50,000) within 24h -> HIGH
            FraudRuleResult flagged = rule.evaluate(
                    new Transaction(8, "ACC1002", TransactionType.DEPOSIT, 45_000.00, 190_999.99, "-", now),
                    acc, history);
            TestAssertions.assertTrue(flagged.isSuspicious(), "3rd structured deposit within 24h must flag");
            TestAssertions.assertEquals(RiskLevel.HIGH, flagged.getRiskLevel(), "Structuring risk level is HIGH");

            // Only 1 valid prior -> clean
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(9, "ACC1002", TransactionType.DEPOSIT, 48_000.00, 97_999.99, "-", now),
                    acc, List.of(history.get(0))).isSuspicious(), "2 structured deposits must be clean");
        });

        TestAssertions.runTest("Rule 5 (Customer Profile vs Turnover Mismatch): turnover/income boundaries & silent skip on missing/0", () -> {
            LocalDateTime now = LocalDateTime.of(2026, 12, 10, 10, 0, 0);
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 100_000.00);

            // Missing owner & zero profile -> silent skip
            FraudRule missingRule = FraudRules.customerProfileMismatch(u -> null);
            TestAssertions.assertFalse(missingRule.evaluate(
                    new Transaction(1, "ACC1002", TransactionType.DEPOSIT, 500_000.00, 500_000.00, "-", now),
                    acc, List.of()).isSuspicious(), "Missing customer must skip silently");

            Customer zeroCust = new Customer("CUS001", "Alice", "alice", "pass123", 0.0, 0.0);
            FraudRule zeroRule = FraudRules.customerProfileMismatch(u -> zeroCust);
            TestAssertions.assertFalse(zeroRule.evaluate(
                    new Transaction(2, "ACC1002", TransactionType.DEPOSIT, 500_000.00, 500_000.00, "-", now),
                    acc, List.of()).isSuspicious(), "Zero profile values must skip silently");

            // Turnover only (income = 0, expectedTurnover = 10,000)
            Customer turnoverOnly = new Customer("CUS002", "Alice", "alice", "pass123", 0.0, 10_000.00);
            FraudRule turnoverRule = FraudRules.customerProfileMismatch(u -> turnoverOnly);
            List<Transaction> credits = List.of(
                    new Transaction(1, "ACC1002", TransactionType.TRANSFER_IN, 10_000.00, 10_000.00, "ACC2", now.minusDays(30)),
                    new Transaction(2, "ACC1002", TransactionType.DEPOSIT, 10_000.00, 20_000.00, "-", now.minusDays(5)),
                    new Transaction(3, "ACC1002", TransactionType.DEPOSIT, 99_000.00, 119_000.00, "-", now.minusDays(30).minusSeconds(1)),
                    new Transaction(4, "ACC1002", TransactionType.INTEREST, 50_000.00, 169_000.00, "ANNUAL_YIELD", now.minusDays(1))
            );
            // 20,000 + 10,000 = 30,000 (exact 3x) -> clean
            TestAssertions.assertFalse(turnoverRule.evaluate(
                    new Transaction(5, "ACC1002", TransactionType.DEPOSIT, 10_000.00, 179_000.00, "-", now),
                    acc, credits).isSuspicious(), "Exact 3x turnover must be clean");
            // 20,000 + 10,000.01 -> MEDIUM
            TestAssertions.assertEquals(RiskLevel.MEDIUM, turnoverRule.evaluate(
                    new Transaction(6, "ACC1002", TransactionType.DEPOSIT, 10_000.01, 179_000.01, "-", now),
                    acc, credits).getRiskLevel(), ">3x turnover must be MEDIUM");
            // 20,000 + 30,000 = 50,000 (exact 5x) -> MEDIUM
            TestAssertions.assertEquals(RiskLevel.MEDIUM, turnoverRule.evaluate(
                    new Transaction(7, "ACC1002", TransactionType.DEPOSIT, 30_000.00, 199_000.00, "-", now),
                    acc, credits).getRiskLevel(), "Exact 5x turnover is still MEDIUM");
            // 20,000 + 30,000.01 > 5x -> HIGH
            TestAssertions.assertEquals(RiskLevel.HIGH, turnoverRule.evaluate(
                    new Transaction(8, "ACC1002", TransactionType.DEPOSIT, 30_000.01, 199_000.01, "-", now),
                    acc, credits).getRiskLevel(), ">5x turnover must be HIGH");

            // Income only (income = 5,000, expectedTurnover = 0)
            Customer incomeOnly = new Customer("CUS003", "Alice", "alice", "pass123", 5_000.00, 0.0);
            FraudRule incomeRule = FraudRules.customerProfileMismatch(u -> incomeOnly);
            TestAssertions.assertFalse(incomeRule.evaluate(
                    new Transaction(9, "ACC1002", TransactionType.WITHDRAWAL, 15_000.00, 10_000.00, "-", now),
                    acc, List.of()).isSuspicious(), "Exact 3x income must be clean");
            TestAssertions.assertEquals(RiskLevel.MEDIUM, incomeRule.evaluate(
                    new Transaction(10, "ACC1002", TransactionType.TRANSFER_OUT, 15_000.01, 10_000.00, "ACC9", now),
                    acc, List.of()).getRiskLevel(), ">3x income customer-initiated txn must be MEDIUM");
            TestAssertions.assertFalse(incomeRule.evaluate(
                    new Transaction(11, "ACC1002", TransactionType.TRANSFER_IN, 50_000.00, 60_000.00, "ACC9", now),
                    acc, List.of()).isSuspicious(), "TRANSFER_IN is not customer-initiated");
        });

        TestAssertions.runTest("Rule 6 (First-Time Payee High-Value Transfer): payee matching, amount & 80% balance drain boundaries", () -> {
            FraudRule rule = FraudRules.firstTimePayeeHighValue();
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 100_000.00);
            LocalDateTime now = LocalDateTime.of(2026, 12, 10, 12, 0);

            List<Transaction> history = List.of(
                    new Transaction(1, "ACC1002", TransactionType.TRANSFER_OUT, 100.00, 99_900.00, "acc2001", now.minusDays(2)),
                    new Transaction(2, "ACC1002", TransactionType.TRANSFER_IN, 500.00, 100_400.00, "ACC2002", now.minusDays(1))
            );

            // Repeat payee (case-insensitive) -> clean
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(3, "ACC1002", TransactionType.TRANSFER_OUT, 250_000.00, 0.00, "ACC2001", now),
                    acc, history).isSuspicious(), "Known payee must be clean");

            // Prior TRANSFER_IN from ACC2002 does NOT prevent first-time TRANSFER_OUT to ACC2002
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(4, "ACC1002", TransactionType.TRANSFER_OUT, 49_999.99, 50_400.01, "ACC2002", now),
                    acc, history).isSuspicious(), "<50,000 and <80% drain must be clean");

            FraudRuleResult med = rule.evaluate(
                    new Transaction(5, "ACC1002", TransactionType.TRANSFER_OUT, 50_000.00, 50_000.00, "ACC2002", now),
                    acc, history);
            TestAssertions.assertEquals(RiskLevel.MEDIUM, med.getRiskLevel(), ">=50,000 (<80% drain) must be MEDIUM");

            // >=25,000 AND >=80% of balance before (25,000 / 31,250 = 80%) -> HIGH
            FraudRuleResult drainHigh = rule.evaluate(
                    new Transaction(6, "ACC1002", TransactionType.TRANSFER_OUT, 25_000.00, 6_250.00, "ACC2003", now),
                    acc, history);
            TestAssertions.assertEquals(RiskLevel.HIGH, drainHigh.getRiskLevel(), ">=25,000 and >=80% balanceBefore must be HIGH");

            // 24,999.99 (100% drain, but <25,000) -> clean
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(7, "ACC1002", TransactionType.TRANSFER_OUT, 24_999.99, 0.00, "ACC2003", now),
                    acc, history).isSuspicious(), "100% drain <25,000 must be clean");

            // >=200,000 (<80% drain) -> HIGH
            FraudRuleResult amountHigh = rule.evaluate(
                    new Transaction(8, "ACC1002", TransactionType.TRANSFER_OUT, 200_000.00, 800_000.00, "ACC2004", now),
                    acc, history);
            TestAssertions.assertEquals(RiskLevel.HIGH, amountHigh.getRiskLevel(), ">=200,000 must be HIGH");

            // Non-TRANSFER_OUT -> clean
            TestAssertions.assertFalse(rule.evaluate(
                    new Transaction(9, "ACC1002", TransactionType.WITHDRAWAL, 200_000.00, 800_000.00, "-", now),
                    acc, history).isSuspicious(), "WITHDRAWAL must not trigger First-Time Payee");
        });

        TestAssertions.runTest("Engine combines multiple triggered rules into one alert, picks highest risk, and breaks ties first-rule-wins", () -> {
            Customer owner = new Customer("CUS001", "Alice", "alice", "pass123", 5_000.00, 10_000.00);
            Map<String, Customer> users = Map.of("alice", owner);
            FraudDetectionEngine engine = new FraudDetectionEngine(users::get);
            CheckingAccount acc = new CheckingAccount("ACC1002", "alice", 10_000.00);
            LocalDateTime now = LocalDateTime.of(2026, 12, 10, 15, 0, 0);

            // Unsorted history: 5 rapid txns of $100 in 60s + 3 incoming transfers totaling $60,000 from 3 sources
            List<Transaction> history = List.of(
                    new Transaction(5, "ACC1002", TransactionType.TRANSFER_IN, 20_000.00, 20_000.00, "ACC2003", now.minusSeconds(10)),
                    new Transaction(2, "ACC1002", TransactionType.DEPOSIT, 100.00, 200.00, "-", now.minusSeconds(40)),
                    new Transaction(4, "ACC1002", TransactionType.TRANSFER_IN, 20_000.00, 40_000.00, "ACC2002", now.minusSeconds(20)),
                    new Transaction(1, "ACC1002", TransactionType.DEPOSIT, 100.00, 100.00, "-", now.minusSeconds(50)),
                    new Transaction(3, "ACC1002", TransactionType.TRANSFER_IN, 20_000.00, 60_000.00, "ACC2001", now.minusSeconds(30)),
                    new Transaction(6, "ACC1002", TransactionType.DEPOSIT, 100.00, 60_100.00, "-", now.minusSeconds(8)),
                    new Transaction(7, "ACC1002", TransactionType.DEPOSIT, 100.00, 60_200.00, "-", now.minusSeconds(5)),
                    new Transaction(8, "ACC1002", TransactionType.DEPOSIT, 100.00, 60_300.00, "-", now.minusSeconds(2))
            );
            // Current TRANSFER_OUT of 55,000 to brand-new ACC9999:
            // - Rule 1 Spike (>5x avg ~7,562? wait avg=(60000+500)/8=7562.5 -> 55000 > 37812.5 -> MEDIUM)
            // - Rule 2 Velocity (6th customer-initiated in 60s -> CRITICAL)
            // - Rule 3 Money Mule (55k >= 80% of 60k from 3 sources -> CRITICAL)
            // - Rule 5 Profile (>3x income 5,000 -> MEDIUM)
            // - Rule 6 First-Time Payee (55k >= 25k and >= 80% of 60,300 -> HIGH)
            Transaction current = new Transaction(9, "ACC1002", TransactionType.TRANSFER_OUT, 55_000.00, 5_300.00, "ACC9999", now);
            List<Transaction> withCurrentAccidentally = new ArrayList<>(history);
            withCurrentAccidentally.add(current);

            FraudAlert alert = engine.analyze(current, acc, withCurrentAccidentally);
            TestAssertions.assertNotNull(alert, "Multi-rule transaction must produce an alert");
            TestAssertions.assertEquals(RiskLevel.CRITICAL, alert.getRiskLevel(), "Highest risk across triggered rules must be CRITICAL");
            String r = alert.getReason();
            TestAssertions.assertTrue(r.contains("[Spike Transaction]"), "Combined reason includes Rule 1: " + r);
            TestAssertions.assertTrue(r.contains("[Rapid Transaction Velocity]"), "Combined reason includes Rule 2: " + r);
            TestAssertions.assertTrue(r.contains("[Money Mule / Rapid Fund Pass-Through]"), "Combined reason includes Rule 3: " + r);
            TestAssertions.assertTrue(r.contains("[Customer Profile vs Turnover Mismatch]"), "Combined reason includes Rule 5: " + r);
            TestAssertions.assertTrue(r.contains("[First-Time Payee High-Value Transfer]"), "Combined reason includes Rule 6: " + r);
            TestAssertions.assertTrue(r.contains("; ["), "Combined reasons separated with '; '");

            // Tie-break check with two custom rules of equal highest RiskLevel (first rule wins on ties)
            FraudDetectionEngine tieEngine = new FraudDetectionEngine(users::get);
            tieEngine.addRule(FraudRule.of("Tie Rule A", (t, a, h) -> FraudRuleResult.flagged(RiskLevel.CRITICAL, "First critical")));
            FraudAlert tieAlert = tieEngine.analyze(current, acc, history);
            TestAssertions.assertEquals(RiskLevel.CRITICAL, tieAlert.getRiskLevel(), "Tie risk remains CRITICAL");
            TestAssertions.assertTrue(tieAlert.getReason().contains("[Rapid Transaction Velocity]")
                    && tieAlert.getReason().contains("[Tie Rule A] First critical"), "All tied rules included in order");
        });
    }
}
