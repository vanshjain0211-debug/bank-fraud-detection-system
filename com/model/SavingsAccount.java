package com.model;

import com.exception.BankException;
import com.exception.InsufficientFundsException;

import java.time.LocalDateTime;

/**
 * Savings Account enforcing a minimum balance requirement and earning interest.
 */
public class SavingsAccount extends Account {
    public static final double DEFAULT_MIN_BALANCE = 500.00;
    public static final double DEFAULT_INTEREST_RATE = 0.035;

    private final double minimumBalance;
    private final double interestRate;

    public SavingsAccount(String accountNumber, String ownerUsername, double initialBalance) {
        this(accountNumber, ownerUsername, initialBalance, AccountStatus.ACTIVE,
                LocalDateTime.now(), DEFAULT_MIN_BALANCE, DEFAULT_INTEREST_RATE);
    }

    public SavingsAccount(String accountNumber, String ownerUsername, double balance,
                          AccountStatus status, LocalDateTime createdAt, double minimumBalance, double interestRate) {
        super(accountNumber, ownerUsername, balance, status, createdAt);
        this.minimumBalance = minimumBalance;
        this.interestRate = interestRate;
    }

    public double getMinimumBalance() { return minimumBalance; }
    public double getInterestRate() { return interestRate; }

    public double applyAnnualInterest() throws BankException {
        ensureOperational("Interest credits");
        if (balance <= 0 || interestRate <= 0) return 0.0;
        double interest = roundCents(balance * interestRate);
        if (interest > 0) balance = roundCents(balance + interest);
        return interest;
    }

    @Override
    public void withdraw(double amount) throws BankException {
        ensureOperational("Withdrawals");
        ensureFinitePositive(amount, "Withdrawal");
        if (roundCents(balance - amount) < minimumBalance) {
            throw new InsufficientFundsException(String.format(
                    "Withdrawal denied. Savings account requires a minimum balance of $%.2f. Current balance: $%.2f",
                    minimumBalance, balance));
        }
        balance = roundCents(balance - amount);
    }

    @Override
    public String getAccountType() { return "SAVINGS"; }
}
