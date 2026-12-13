package com.service;

import com.exception.*;
import com.fraud.FraudDetectionEngine;
import com.fraud.RiskLevel;
import com.model.*;
import com.repository.AccountRepository;
import com.repository.FraudAlertRepository;
import com.repository.TransactionRepository;
import com.util.AppLogger;
import com.util.IdGenerator;
import com.util.ValidationUtil;

import java.util.Comparator;
import java.util.List;

public class BankingServiceImpl implements BankingService {
    private final AccountRepository accountRepo;
    private final TransactionRepository txnRepo;
    private final FraudAlertRepository alertRepo;
    private final FraudDetectionEngine fraudEngine;
    private int nextAccNumber = 1001;

    public BankingServiceImpl(AccountRepository accountRepo, TransactionRepository txnRepo,
                              FraudAlertRepository alertRepo, FraudDetectionEngine fraudEngine) {
        this.accountRepo = accountRepo;
        this.txnRepo = txnRepo;
        this.alertRepo = alertRepo;
        this.fraudEngine = fraudEngine;
        initSequence();
    }

    private void initSequence() {
        for (Account a : accountRepo.findAll()) {
            try {
                int num = Integer.parseInt(a.getAccountNumber().replace("ACC", ""));
                if (num >= nextAccNumber) nextAccNumber = num + 1;
            } catch (NumberFormatException ignored) {}
        }
        fraudEngine.setNextAlertId(alertRepo.getNextId());
    }

    @Override
    public Account openSavingsAccount(Customer customer, double initialDeposit) throws BankException {
        ValidationUtil.validateNonNegativeAmount(initialDeposit, "Initial deposit");
        return openAccount(customer, new SavingsAccount(IdGenerator.formatAccountNumber(nextAccNumber++), customer.getUsername(), 0.0), initialDeposit);
    }

    @Override
    public Account openCheckingAccount(Customer customer, double initialDeposit) throws BankException {
        ValidationUtil.validateNonNegativeAmount(initialDeposit, "Initial deposit");
        return openAccount(customer, new CheckingAccount(IdGenerator.formatAccountNumber(nextAccNumber++), customer.getUsername(), 0.0), initialDeposit);
    }

    private Account openAccount(Customer customer, Account account, double initialDeposit) throws BankException {
        if (customer == null) throw new AuthenticationException("Authenticated customer is required.");
        if (initialDeposit > 0) account.deposit(initialDeposit);
        accountRepo.save(account);
        if (initialDeposit > 0) {
            recordTransaction(account, TransactionType.DEPOSIT, initialDeposit, "-", true);
        }
        return account;
    }

    @Override
    public void deposit(Customer customer, String accountNumber, double amount) throws BankException {
        ValidationUtil.validatePositiveAmount(amount, "Deposit");
        Account account = getOwnedAccount(customer, accountNumber);
        account.deposit(amount);
        accountRepo.save(account);
        recordTransaction(account, TransactionType.DEPOSIT, amount, "-", true);
    }

    @Override
    public void withdraw(Customer customer, String accountNumber, double amount) throws BankException {
        ValidationUtil.validatePositiveAmount(amount, "Withdrawal");
        Account account = getOwnedAccount(customer, accountNumber);
        account.withdraw(amount);
        accountRepo.save(account);
        recordTransaction(account, TransactionType.WITHDRAWAL, amount, "-", true);
    }

    @Override
    public void transfer(Customer customer, String fromAccount, String toAccount, double amount) throws BankException {
        ValidationUtil.validateNonBlank(fromAccount, "Source account number");
        ValidationUtil.validateNonBlank(toAccount, "Destination account number");
        ValidationUtil.validatePositiveAmount(amount, "Transfer");

        String fromNo = fromAccount.trim(), toNo = toAccount.trim();
        if (fromNo.equalsIgnoreCase(toNo)) {
            throw new InvalidTransactionException("Cannot transfer funds to the same account.");
        }

        Account from = getOwnedAccount(customer, fromNo);
        Account to = accountRepo.findByAccountNumber(toNo);
        if (to == null) throw new ResourceNotFoundException("Destination account '" + toNo + "' not found.");
        if (to.getStatus() == AccountStatus.FROZEN) throw new AccountFrozenException("Destination account is FROZEN and cannot receive transfers.");
        if (to.getStatus() == AccountStatus.CLOSED) throw new InvalidTransactionException("Destination account is CLOSED and cannot receive transfers.");

        from.withdraw(amount);
        try {
            to.deposit(amount);
        } catch (BankException e) {
            try {
                from.deposit(amount);
            } catch (BankException rollbackError) {
                AppLogger.warn("Failed to rollback source account after transfer error", rollbackError);
            }
            throw e;
        }

        accountRepo.save(from);
        accountRepo.save(to);
        recordTransaction(from, TransactionType.TRANSFER_OUT, amount, to.getAccountNumber(), true);
        recordTransaction(to, TransactionType.TRANSFER_IN, amount, from.getAccountNumber(), false);
    }

    @Override
    public void closeAccount(Customer customer, String accountNumber) throws BankException {
        Account account = getOwnedAccount(customer, accountNumber);
        if (account.getStatus() == AccountStatus.CLOSED) throw new InvalidTransactionException("Account " + account.getAccountNumber() + " is already CLOSED.");
        if (account.getStatus() == AccountStatus.FROZEN) throw new AccountFrozenException("Frozen account cannot be closed until unfrozen.");
        if (Math.abs(account.getBalance()) > 0.005) {
            throw new InvalidTransactionException(String.format("Account %s must have a $0.00 balance before closing (current: $%.2f).",
                    account.getAccountNumber(), account.getBalance()));
        }
        account.setStatus(AccountStatus.CLOSED);
        accountRepo.save(account);
    }

    @Override
    public int applyInterestToSavingsAccounts() throws BankException {
        int count = 0;
        for (Account account : accountRepo.findAll()) {
            if (account instanceof SavingsAccount sa && sa.isActive() && sa.getBalance() > 0) {
                double interest = sa.applyAnnualInterest();
                if (interest > 0) {
                    accountRepo.save(sa);
                    recordTransaction(sa, TransactionType.INTEREST, interest, "ANNUAL_YIELD", false);
                    count++;
                }
            }
        }
        return count;
    }

    @Override
    public List<Account> getCustomerAccounts(Customer customer) {
        return customer == null ? List.of() : accountRepo.findByOwner(customer.getUsername());
    }

    @Override
    public double getTotalBalance(Customer customer) {
        return getCustomerAccounts(customer).stream()
                .filter(a -> a.getStatus() != AccountStatus.CLOSED)
                .mapToDouble(Account::getBalance)
                .sum();
    }

    @Override
    public Account getOwnedAccount(Customer customer, String accountNumber) throws BankException {
        if (customer == null) throw new AuthenticationException("Customer authentication required.");
        ValidationUtil.validateNonBlank(accountNumber, "Account number");
        Account account = accountRepo.findByAccountNumber(accountNumber.trim());
        if (account == null || !account.getOwnerUsername().equalsIgnoreCase(customer.getUsername())) {
            throw new ResourceNotFoundException("You do not own an account with number " + accountNumber + ".");
        }
        return account;
    }

    @Override
    public List<Transaction> getAccountHistory(Customer customer, String accountNumber) throws BankException {
        return txnRepo.findByAccountNumber(getOwnedAccount(customer, accountNumber).getAccountNumber());
    }

    @Override
    public List<Transaction> getFilteredHistory(Customer customer, String accountNumber, TransactionType typeFilter) throws BankException {
        return getAccountHistory(customer, accountNumber).stream()
                .filter(t -> typeFilter == null || t.getType() == typeFilter)
                .sorted(Comparator.comparing(Transaction::getTimestamp).reversed().thenComparingInt(Transaction::getId).reversed())
                .toList();
    }

    @Override
    public List<Account> getAllAccounts() {
        return accountRepo.findAll();
    }

    private void recordTransaction(Account account, TransactionType type, double amount, String related, boolean analyzeFraud) throws BankException {
        List<Transaction> priorHistory = analyzeFraud ? txnRepo.findByAccountNumber(account.getAccountNumber()) : List.of();
        Transaction t = new Transaction(txnRepo.getNextId(), account.getAccountNumber(), type, amount, account.getBalance(), related);
        txnRepo.save(t);

        if (analyzeFraud) {
            FraudAlert alert = fraudEngine.analyze(t, account, priorHistory);
            if (alert != null) {
                alertRepo.save(alert);
                AppLogger.debug("Generated alert #" + alert.getAlertId() + " [" + alert.getRiskLevel() + "] for " + account.getAccountNumber());
                if (alert.getRiskLevel() == RiskLevel.CRITICAL) {
                    account.setStatus(AccountStatus.FROZEN);
                    accountRepo.save(account);
                    System.out.println("🚨 CRITICAL SECURITY ALERT: Account " + account.getAccountNumber()
                            + " auto-frozen due to critical fraud alert (#" + alert.getAlertId() + ").");
                }
            }
        }
    }
}
