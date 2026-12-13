package com.model;

import com.exception.BankException;
import com.exception.InsufficientFundsException;

import java.time.LocalDateTime;

/**
 * Checking Account offering overdraft protection up to a specified limit.
 */
public class CheckingAccount extends Account {
    public static final double DEFAULT_OVERDRAFT_LIMIT = 1000.00;
    private final double overdraftLimit;

    public CheckingAccount(String accountNumber, String ownerUsername, double initialBalance) {
        this(accountNumber, ownerUsername, initialBalance, AccountStatus.ACTIVE,
                LocalDateTime.now(), DEFAULT_OVERDRAFT_LIMIT);
    }

    public CheckingAccount(String accountNumber, String ownerUsername, double balance,
                           AccountStatus status, LocalDateTime createdAt, double overdraftLimit) {
        super(accountNumber, ownerUsername, balance, status, createdAt);
        this.overdraftLimit = overdraftLimit;
    }

    public double getOverdraftLimit() { return overdraftLimit; }

    @Override
    public void withdraw(double amount) throws BankException {
        ensureOperational("Withdrawals");
        ensureFinitePositive(amount, "Withdrawal");
        if (roundCents(balance - amount) < -overdraftLimit) {
            throw new InsufficientFundsException(String.format(
                    "Withdrawal denied. Exceeds overdraft limit ($%.2f). Current balance: $%.2f",
                    overdraftLimit, balance));
        }
        balance = roundCents(balance - amount);
    }

    @Override
    public String getAccountType() { return "CHECKING"; }
}
