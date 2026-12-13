package com.fraud;

import com.model.Customer;
import com.model.Transaction;
import com.model.TransactionType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Factory for the 6 lambda-based fraud detection rules.
 * Thresholds are configurable project defaults.
 */
public final class FraudRules {
    // 1. Spike Transaction
    public static final int SPIKE_MIN_PRIOR_TRANSACTIONS = 3;
    public static final double SPIKE_MIN_AMOUNT = 10_000.00;
    public static final double SPIKE_MEDIUM_MULTIPLIER = 5.0;
    public static final double SPIKE_HIGH_MULTIPLIER = 10.0;

    // 2. Rapid Transaction Velocity
    public static final int VELOCITY_WINDOW_SECONDS = 60;
    public static final int VELOCITY_HIGH_COUNT = 4;
    public static final int VELOCITY_CRITICAL_COUNT = 6;
    public static final int VELOCITY_DAILY_MEDIUM_COUNT = 15;

    // 3. Money Mule / Rapid Fund Pass-Through
    public static final int MULE_WINDOW_MINUTES = 60;
    public static final double MULE_MIN_INFLOW = 10_000.00;
    public static final double MULE_OUTFLOW_RATIO = 0.80;
    public static final int MULE_CRITICAL_SOURCE_COUNT = 3;

    // 4. Structuring / Smurfing
    public static final int STRUCTURING_WINDOW_HOURS = 24;
    public static final double STRUCTURING_MIN_AMOUNT = 45_000.00;
    public static final double STRUCTURING_MAX_EXCLUSIVE_AMOUNT = 50_000.00;
    public static final int STRUCTURING_MIN_COUNT = 3;

    // 5. Customer Profile vs Turnover Mismatch
    public static final int PROFILE_TURNOVER_WINDOW_DAYS = 30;
    public static final double PROFILE_TURNOVER_MEDIUM_MULTIPLIER = 3.0;
    public static final double PROFILE_TURNOVER_HIGH_MULTIPLIER = 5.0;
    public static final double PROFILE_INCOME_MEDIUM_MULTIPLIER = 3.0;

    // 6. First-Time Payee High-Value Transfer
    public static final double FIRST_PAYEE_MEDIUM_AMOUNT = 50_000.00;
    public static final double FIRST_PAYEE_HIGH_AMOUNT = 200_000.00;
    public static final double FIRST_PAYEE_DRAIN_MIN_AMOUNT = 25_000.00;
    public static final double FIRST_PAYEE_DRAIN_RATIO = 0.80;

    private static final double RATIO_EPSILON = 1e-9;

    private FraudRules() {}

    public static List<FraudRule> all(Function<String, Customer> customerLookup) {
        return List.of(
                spikeTransaction(),
                rapidTransactionVelocity(),
                moneyMulePassThrough(),
                structuringSmurfing(),
                customerProfileMismatch(customerLookup),
                firstTimePayeeHighValue()
        );
    }

    public static FraudRule spikeTransaction() {
        return FraudRule.of("Spike Transaction", (txn, account, history) -> {
            if (txn == null || txn.getType() == TransactionType.INTEREST || txn.getAmount() < SPIKE_MIN_AMOUNT) {
                return FraudRuleResult.clean();
            }
            List<Transaction> prior = safeHistory(history).toList();
            if (prior.size() < SPIKE_MIN_PRIOR_TRANSACTIONS) {
                return FraudRuleResult.clean();
            }
            double avg = prior.stream().mapToDouble(Transaction::getAmount).average().orElse(0.0);
            if (avg <= 0) {
                return FraudRuleResult.clean();
            }
            if (txn.getAmount() > avg * SPIKE_HIGH_MULTIPLIER) {
                return FraudRuleResult.flagged(RiskLevel.HIGH,
                        String.format(Locale.US, "Amount ($%.2f) exceeds %.0fx prior average ($%.2f)",
                                txn.getAmount(), SPIKE_HIGH_MULTIPLIER, avg));
            }
            if (txn.getAmount() > avg * SPIKE_MEDIUM_MULTIPLIER) {
                return FraudRuleResult.flagged(RiskLevel.MEDIUM,
                        String.format(Locale.US, "Amount ($%.2f) exceeds %.0fx prior average ($%.2f)",
                                txn.getAmount(), SPIKE_MEDIUM_MULTIPLIER, avg));
            }
            return FraudRuleResult.clean();
        });
    }

    public static FraudRule rapidTransactionVelocity() {
        return FraudRule.of("Rapid Transaction Velocity", (txn, account, history) -> {
            if (txn == null || !isCustomerInitiated(txn.getType()) || txn.getTimestamp() == null) {
                return FraudRuleResult.clean();
            }
            LocalDateTime now = txn.getTimestamp();
            LocalDateTime windowStart = now.minusSeconds(VELOCITY_WINDOW_SECONDS);
            List<Transaction> customerPrior = safeHistory(history)
                    .filter(t -> isCustomerInitiated(t.getType()))
                    .toList();

            long recentCount = 1 + customerPrior.stream()
                    .filter(t -> isWithinWindow(t, windowStart, now))
                    .count();
            if (recentCount >= VELOCITY_CRITICAL_COUNT) {
                return FraudRuleResult.flagged(RiskLevel.CRITICAL,
                        String.format("%d customer-initiated transactions within %d seconds",
                                recentCount, VELOCITY_WINDOW_SECONDS));
            }
            if (recentCount >= VELOCITY_HIGH_COUNT) {
                return FraudRuleResult.flagged(RiskLevel.HIGH,
                        String.format("%d customer-initiated transactions within %d seconds",
                                recentCount, VELOCITY_WINDOW_SECONDS));
            }

            long dailyCount = 1 + customerPrior.stream()
                    .filter(t -> t.getTimestamp() != null
                            && t.getTimestamp().toLocalDate().equals(now.toLocalDate())
                            && !t.getTimestamp().isAfter(now))
                    .count();
            if (dailyCount >= VELOCITY_DAILY_MEDIUM_COUNT) {
                return FraudRuleResult.flagged(RiskLevel.MEDIUM,
                        String.format("%d customer-initiated transactions on %s",
                                dailyCount, now.toLocalDate()));
            }
            return FraudRuleResult.clean();
        });
    }

    public static FraudRule moneyMulePassThrough() {
        return FraudRule.of("Money Mule / Rapid Fund Pass-Through", (txn, account, history) -> {
            if (txn == null || txn.getTimestamp() == null
                    || (txn.getType() != TransactionType.TRANSFER_OUT && txn.getType() != TransactionType.WITHDRAWAL)) {
                return FraudRuleResult.clean();
            }
            LocalDateTime now = txn.getTimestamp();
            LocalDateTime windowStart = now.minusMinutes(MULE_WINDOW_MINUTES);
            List<Transaction> windowTxns = safeHistory(history)
                    .filter(t -> isWithinWindow(t, windowStart, now))
                    .toList();

            double inflow = windowTxns.stream()
                    .filter(t -> t.getType() == TransactionType.TRANSFER_IN)
                    .mapToDouble(Transaction::getAmount)
                    .sum();
            if (inflow < MULE_MIN_INFLOW) {
                return FraudRuleResult.clean();
            }

            double priorOutflow = windowTxns.stream()
                    .filter(t -> t.getType() == TransactionType.TRANSFER_OUT || t.getType() == TransactionType.WITHDRAWAL)
                    .mapToDouble(Transaction::getAmount)
                    .sum();
            double totalOutflow = priorOutflow + txn.getAmount();
            if (totalOutflow + RATIO_EPSILON < inflow * MULE_OUTFLOW_RATIO) {
                return FraudRuleResult.clean();
            }

            long distinctSources = windowTxns.stream()
                    .filter(t -> t.getType() == TransactionType.TRANSFER_IN)
                    .map(Transaction::getRelatedAccount)
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty() && !"-".equals(s))
                    .map(s -> s.toUpperCase(Locale.ROOT))
                    .distinct()
                    .count();

            if (distinctSources >= MULE_CRITICAL_SOURCE_COUNT) {
                return FraudRuleResult.flagged(RiskLevel.CRITICAL,
                        String.format(Locale.US, "Rapid pass-through of $%.2f against $%.2f inflow from %d source accounts in %d min",
                                totalOutflow, inflow, distinctSources, MULE_WINDOW_MINUTES));
            }
            return FraudRuleResult.flagged(RiskLevel.HIGH,
                    String.format(Locale.US, "Rapid pass-through of $%.2f against $%.2f inflow in %d min",
                            totalOutflow, inflow, MULE_WINDOW_MINUTES));
        });
    }

    public static FraudRule structuringSmurfing() {
        return FraudRule.of("Structuring / Smurfing", (txn, account, history) -> {
            if (txn == null || txn.getType() != TransactionType.DEPOSIT || txn.getTimestamp() == null
                    || txn.getAmount() < STRUCTURING_MIN_AMOUNT || txn.getAmount() >= STRUCTURING_MAX_EXCLUSIVE_AMOUNT) {
                return FraudRuleResult.clean();
            }
            LocalDateTime now = txn.getTimestamp();
            LocalDateTime windowStart = now.minusHours(STRUCTURING_WINDOW_HOURS);
            long count = 1 + safeHistory(history)
                    .filter(t -> t.getType() == TransactionType.DEPOSIT)
                    .filter(t -> t.getAmount() >= STRUCTURING_MIN_AMOUNT && t.getAmount() < STRUCTURING_MAX_EXCLUSIVE_AMOUNT)
                    .filter(t -> isWithinWindow(t, windowStart, now))
                    .count();
            if (count >= STRUCTURING_MIN_COUNT) {
                return FraudRuleResult.flagged(RiskLevel.HIGH,
                        String.format(Locale.US, "%d structured deposits in [$%.0f, $%.0f) within %d hours",
                                count, STRUCTURING_MIN_AMOUNT, STRUCTURING_MAX_EXCLUSIVE_AMOUNT, STRUCTURING_WINDOW_HOURS));
            }
            return FraudRuleResult.clean();
        });
    }

    public static FraudRule customerProfileMismatch(Function<String, Customer> customerLookup) {
        return FraudRule.of("Customer Profile vs Turnover Mismatch", (txn, account, history) -> {
            if (txn == null || account == null || customerLookup == null
                    || !isCustomerInitiated(txn.getType()) || txn.getTimestamp() == null) {
                return FraudRuleResult.clean();
            }
            Customer owner = customerLookup.apply(account.getOwnerUsername());
            if (owner == null) {
                return FraudRuleResult.clean();
            }

            RiskLevel level = null;
            StringBuilder reason = new StringBuilder();

            double expectedTurnover = owner.getExpectedMonthlyTurnover();
            if (txn.getType() == TransactionType.DEPOSIT && Double.isFinite(expectedTurnover) && expectedTurnover > 0) {
                LocalDateTime now = txn.getTimestamp();
                LocalDateTime windowStart = now.minusDays(PROFILE_TURNOVER_WINDOW_DAYS);
                double priorCredits = safeHistory(history)
                        .filter(t -> t.getType() == TransactionType.DEPOSIT || t.getType() == TransactionType.TRANSFER_IN)
                        .filter(t -> isWithinWindow(t, windowStart, now))
                        .mapToDouble(Transaction::getAmount)
                        .sum();
                double totalCredits = priorCredits + txn.getAmount();
                if (totalCredits > expectedTurnover * PROFILE_TURNOVER_HIGH_MULTIPLIER) {
                    level = RiskLevel.HIGH;
                    reason.append(String.format(Locale.US,
                            "30-day credits ($%.2f) exceed %.0fx expected monthly turnover ($%.2f)",
                            totalCredits, PROFILE_TURNOVER_HIGH_MULTIPLIER, expectedTurnover));
                } else if (totalCredits > expectedTurnover * PROFILE_TURNOVER_MEDIUM_MULTIPLIER) {
                    level = RiskLevel.MEDIUM;
                    reason.append(String.format(Locale.US,
                            "30-day credits ($%.2f) exceed %.0fx expected monthly turnover ($%.2f)",
                            totalCredits, PROFILE_TURNOVER_MEDIUM_MULTIPLIER, expectedTurnover));
                }
            }

            double declaredIncome = owner.getDeclaredMonthlyIncome();
            if (Double.isFinite(declaredIncome) && declaredIncome > 0
                    && txn.getAmount() > declaredIncome * PROFILE_INCOME_MEDIUM_MULTIPLIER) {
                if (level == null) {
                    level = RiskLevel.MEDIUM;
                }
                if (reason.length() > 0) {
                    reason.append(" and ");
                }
                reason.append(String.format(Locale.US,
                        "Transaction ($%.2f) exceeds %.0fx declared monthly income ($%.2f)",
                        txn.getAmount(), PROFILE_INCOME_MEDIUM_MULTIPLIER, declaredIncome));
            }

            return level == null ? FraudRuleResult.clean() : FraudRuleResult.flagged(level, reason.toString());
        });
    }

    public static FraudRule firstTimePayeeHighValue() {
        return FraudRule.of("First-Time Payee High-Value Transfer", (txn, account, history) -> {
            if (txn == null || txn.getType() != TransactionType.TRANSFER_OUT) {
                return FraudRuleResult.clean();
            }
            String dest = txn.getRelatedAccount() == null ? "" : txn.getRelatedAccount().trim();
            if (dest.isEmpty() || "-".equals(dest)) {
                return FraudRuleResult.clean();
            }
            boolean seenPayee = safeHistory(history)
                    .filter(t -> t.getType() == TransactionType.TRANSFER_OUT)
                    .filter(t -> t.getTimestamp() == null || txn.getTimestamp() == null || !t.getTimestamp().isAfter(txn.getTimestamp()))
                    .map(Transaction::getRelatedAccount)
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .anyMatch(dest::equalsIgnoreCase);
            if (seenPayee) {
                return FraudRuleResult.clean();
            }

            double amount = txn.getAmount();
            double balanceBefore = txn.getBalanceAfter() + amount;
            boolean highAmount = amount >= FIRST_PAYEE_HIGH_AMOUNT;
            boolean highDrain = amount >= FIRST_PAYEE_DRAIN_MIN_AMOUNT
                    && balanceBefore > 0
                    && amount + RATIO_EPSILON >= balanceBefore * FIRST_PAYEE_DRAIN_RATIO;

            if (highAmount || highDrain) {
                return FraudRuleResult.flagged(RiskLevel.HIGH,
                        String.format(Locale.US, "First-time transfer of $%.2f to %s (balance before: $%.2f)",
                                amount, dest, balanceBefore));
            }
            if (amount >= FIRST_PAYEE_MEDIUM_AMOUNT) {
                return FraudRuleResult.flagged(RiskLevel.MEDIUM,
                        String.format(Locale.US, "First-time high-value transfer of $%.2f to %s",
                                amount, dest));
            }
            return FraudRuleResult.clean();
        });
    }

    private static Stream<Transaction> safeHistory(List<Transaction> history) {
        return (history == null ? Stream.<Transaction>empty() : history.stream())
                .filter(Objects::nonNull)
                .filter(t -> t.getType() != TransactionType.INTEREST);
    }

    private static boolean isCustomerInitiated(TransactionType type) {
        return type == TransactionType.DEPOSIT || type == TransactionType.WITHDRAWAL || type == TransactionType.TRANSFER_OUT;
    }

    private static boolean isWithinWindow(Transaction past, LocalDateTime windowStart, LocalDateTime windowEnd) {
        LocalDateTime ts = past.getTimestamp();
        return ts != null && windowEnd != null && !ts.isBefore(windowStart) && !ts.isAfter(windowEnd);
    }
}
