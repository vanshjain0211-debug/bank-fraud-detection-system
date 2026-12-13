package com.fraud;

import com.model.Account;
import com.model.Customer;
import com.model.FraudAlert;
import com.model.Transaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Composite Fraud Detection Engine running all configured rules.
 */
public class FraudDetectionEngine {
    private final List<FraudRule> rules = new ArrayList<>();
    private int nextAlertId = 1;

    private record TriggeredRule(String ruleName, FraudRuleResult result) {}

    public FraudDetectionEngine() {
        this(username -> null);
    }

    public FraudDetectionEngine(Function<String, Customer> customerLookup) {
        registerDefaultRules(customerLookup);
    }

    public void registerDefaultRules() {
        registerDefaultRules(username -> null);
    }

    public void registerDefaultRules(Function<String, Customer> customerLookup) {
        rules.clear();
        rules.addAll(FraudRules.all(customerLookup));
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

        List<Transaction> priorHistory = history == null
                ? Collections.emptyList()
                : history.stream()
                        .filter(t -> t != null && t.getId() != transaction.getId())
                        .collect(Collectors.toList());

        List<TriggeredRule> triggered = rules.stream()
                .map(rule -> new TriggeredRule(rule.getRuleName(), rule.evaluate(transaction, account, priorHistory)))
                .filter(t -> t.result() != null && t.result().isSuspicious())
                .toList();

        if (triggered.isEmpty()) {
            return null;
        }

        RiskLevel highestRisk = triggered.stream()
                .max(Comparator.comparingInt(t -> t.result().getRiskLevel().ordinal()))
                .map(t -> t.result().getRiskLevel())
                .orElse(RiskLevel.LOW);

        String combinedReason = triggered.stream()
                .map(t -> "[" + t.ruleName() + "] " + t.result().getReason())
                .collect(Collectors.joining("; "));

        return new FraudAlert(nextAlertId++, transaction.getAccountNumber(), transaction.getId(),
                transaction.getAmount(), combinedReason, highestRisk);
    }
}
