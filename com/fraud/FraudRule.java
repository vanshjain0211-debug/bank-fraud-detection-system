package com.fraud;

import com.model.Account;
import com.model.Transaction;

import java.util.List;
import java.util.Objects;

/**
 * Strategy interface for fraud detection rules.
 */
public interface FraudRule {
    @FunctionalInterface
    interface Evaluator {
        FraudRuleResult evaluate(Transaction transaction, Account account, List<Transaction> history);
    }

    String getRuleName();

    FraudRuleResult evaluate(Transaction transaction, Account account, List<Transaction> history);

    static FraudRule of(String name, Evaluator evaluator) {
        Objects.requireNonNull(name, "Rule name must not be null");
        Objects.requireNonNull(evaluator, "Evaluator must not be null");
        return new FraudRule() {
            @Override
            public String getRuleName() {
                return name;
            }

            @Override
            public FraudRuleResult evaluate(Transaction transaction, Account account, List<Transaction> history) {
                return evaluator.evaluate(transaction, account, history);
            }
        };
    }
}
