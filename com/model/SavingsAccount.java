package com.model;

import com.exception.BankException;
import com.exception.InsufficientFundsException;

import java.time.LocalDateTime;

/**
 * Savings Account enforcing a minimum balance requirement and earning interest.
 */
public class SavingsAccount extends Account {
    public static final double DEFAULT_MIN_BALANCE = 500.00;
    public static final double DEFAULT_INTEREST_RATE = 0.035; // 3.5%

    private final double minimumBalance;
    private final double interestRate;

    public SavingsAccount(String accountNumber, String ownerUsername, double initialBalance) {
        super(accountNumber, ownerUsername, initialBalance);
        this.minimumBalance = DEFAULT_MIN_BALANCE;
        this.interestRate = DEFAULT_INTEREST_RATE;
    }

    public SavingsAccount(String accountNumber, String ownerUsername, double balance,
                          AccountStatus status, LocalDateTime createdAt, double minimumBalance, double interestRate) {
        super(accountNumber, ownerUsername, balance, status, createdAt);
        this.minimumBalance = minimumBalance;
        this.interestRate = interestRate;
    }

    public double getMinimumBalance() {
        return minimumBalance;
    }

    public double getInterestRate() {
        return interestRate;
    }

    /**
     * Calculates and credits annual interest if the account is active with a positive balance.
     *
     * @return the interest amount credited, or 0.0 if balance is not positive
     */
    public double applyAnnualInterest() throws BankException {
        ensureOperational("Interest credits");
        if (balance <= 0 || interestRate <= 0) {
            return 0.0;
        }
        double interest = Math.round(balance * interestRate * 100.0) / 100.0;
        if (interest > 0) {
            balance += interest;
        }
        return interest;
    }

    @Override
    public void withdraw(double amount) throws BankException {
        ensureOperational("Withdrawals");
        ensureFinitePositive(amount, "Withdrawal");
        if (balance - amount < minimumBalance) {
            throw new InsufficientFundsException(String.format(
                    "Withdrawal denied. Savings account requires a minimum balance of $%.2f. Current balance: $%.2f",
                    minimumBalance, balance));
        }
        balance -= amount;
    }

    @Override
    public String getAccountType() {
        return "SAVINGS";
    }
}
