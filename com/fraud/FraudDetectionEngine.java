package com.fraud;

import com.model.Account;
import com.model.FraudAlert;
import com.model.Transaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Composite Fraud Detection Engine running all configured rules.
 */
public class FraudDetectionEngine {
    private final List<FraudRule> rules = new ArrayList<>();
    private int nextAlertId = 1;

    public FraudDetectionEngine() {
        registerDefaultRules();
    }

    public void registerDefaultRules() {
        rules.add(new LargeTransactionRule());
        rules.add(new SpikeTransactionRule());
        rules.add(new RapidTransactionRule());
        rules.add(new HighFrequencyRule());
        rules.add(new ConsecutiveWithdrawalRule());
    }

    public void addRule(FraudRule rule) {
        if (rule != null) {
            rules.add(rule);
        }
    }

    public List<FraudRule> getRules() {
        return new ArrayList<>(rules);
    }

    public synchronized int getNextAlertId() {
        return nextAlertId;
    }

    public synchronized void setNextAlertId(int id) {
        if (id > 0) {
            this.nextAlertId = id;
        }
    }

    public synchronized FraudAlert analyze(Transaction transaction, Account account, List<Transaction> history) {
        if (transaction == null || account == null) {
            return null;
        }

        // Normalize to prior-only chronological history so rules never double-count the current transaction.
        List<Transaction> priorHistory = history == null
                ? Collections.emptyList()
                : history.stream()
                        .filter(t -> t != null && t.getId() != transaction.getId())
                        .sorted(Comparator.comparing(Transaction::getTimestamp).thenComparingInt(Transaction::getId))
                        .collect(Collectors.toList());

        FraudRuleResult worstResult = null;
        for (FraudRule rule : rules) {
            FraudRuleResult result = rule.evaluate(transaction, account, priorHistory);
            if (result != null && result.isSuspicious()) {
                if (worstResult == null || result.getRiskLevel().ordinal() > worstResult.getRiskLevel().ordinal()) {
                    worstResult = result;
                }
            }
        }

        if (worstResult != null) {
            return new FraudAlert(nextAlertId++, transaction.getAccountNumber(), transaction.getId(),
                    transaction.getAmount(), worstResult.getReason(), worstResult.getRiskLevel());
        }

        return null;
    }
}
