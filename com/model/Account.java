package com.model;

import com.exception.AccountFrozenException;
import com.exception.BankException;
import com.exception.InvalidTransactionException;

import java.time.LocalDateTime;

/**
 * Abstract base class for all bank accounts.
 */
public abstract class Account {
    private final String accountNumber;
    private final String ownerUsername;
    protected double balance;
    private AccountStatus status;
    private final LocalDateTime createdAt;

    public Account(String accountNumber, String ownerUsername, double initialBalance) {
        this(accountNumber, ownerUsername, initialBalance, AccountStatus.ACTIVE, LocalDateTime.now());
    }

    public Account(String accountNumber, String ownerUsername, double balance, AccountStatus status, LocalDateTime createdAt) {
        this.accountNumber = accountNumber;
        this.ownerUsername = ownerUsername;
        this.balance = roundCents(balance);
        this.status = status;
        this.createdAt = createdAt;
    }

    protected static double roundCents(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public String getAccountNumber() { return accountNumber; }
    public String getOwnerUsername() { return ownerUsername; }
    public double getBalance() { return balance; }
    public AccountStatus getStatus() { return status; }
    public void setStatus(AccountStatus status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public boolean isActive() { return status == AccountStatus.ACTIVE; }

    protected void ensureOperational(String operation) throws BankException {
        if (status == AccountStatus.FROZEN) {
            throw new AccountFrozenException("Account " + accountNumber + " is FROZEN. " + operation + " are temporarily restricted.");
        }
        if (status == AccountStatus.CLOSED) {
            throw new InvalidTransactionException("Account " + accountNumber + " is CLOSED. " + operation + " are not permitted.");
        }
    }

    protected void ensureFinitePositive(double amount, String operation) throws InvalidTransactionException {
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new InvalidTransactionException(operation + " amount must be strictly greater than 0.");
        }
    }

    public void deposit(double amount) throws BankException {
        ensureOperational("Deposits");
        ensureFinitePositive(amount, "Deposit");
        balance = roundCents(balance + amount);
    }

    public abstract void withdraw(double amount) throws BankException;
    public abstract String getAccountType();

    @Override
    public String toString() {
        return String.format("[%s] Account: %s | Owner: %s | Balance: $%.2f | Status: %s",
                getAccountType(), accountNumber, ownerUsername, balance, status);
    }
}
