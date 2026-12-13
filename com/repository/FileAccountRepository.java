package com.repository;

import com.exception.BankException;
import com.model.Account;
import com.model.AccountStatus;
import com.model.CheckingAccount;
import com.model.SavingsAccount;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FileAccountRepository implements AccountRepository {
    private final String filePath;
    private final List<Account> cache = new ArrayList<>();

    public FileAccountRepository(String filePath) {
        this.filePath = filePath;
        CsvStorageUtil.loadCsv(filePath, 6, parts -> {
            double balance = Double.parseDouble(parts[3]);
            AccountStatus status = AccountStatus.valueOf(parts[4]);
            LocalDateTime createdAt = LocalDateTime.parse(parts[5]);
            if ("SAVINGS".equalsIgnoreCase(parts[0])) {
                double minBal = parts.length > 6 ? Double.parseDouble(parts[6]) : SavingsAccount.DEFAULT_MIN_BALANCE;
                double rate = parts.length > 7 ? Double.parseDouble(parts[7]) : SavingsAccount.DEFAULT_INTEREST_RATE;
                cache.add(new SavingsAccount(parts[1], parts[2], balance, status, createdAt, minBal, rate));
            } else if ("CHECKING".equalsIgnoreCase(parts[0])) {
                double overdraft = parts.length > 6 ? Double.parseDouble(parts[6]) : CheckingAccount.DEFAULT_OVERDRAFT_LIMIT;
                cache.add(new CheckingAccount(parts[1], parts[2], balance, status, createdAt, overdraft));
            }
        });
    }

    private void persist() throws BankException {
        List<String> lines = new ArrayList<>();
        for (Account a : cache) {
            if (a instanceof SavingsAccount sa) {
                lines.add(String.format(Locale.US, "SAVINGS,%s,%s,%.2f,%s,%s,%.2f,%.4f",
                        sa.getAccountNumber(), sa.getOwnerUsername(), sa.getBalance(),
                        sa.getStatus(), sa.getCreatedAt(), sa.getMinimumBalance(), sa.getInterestRate()));
            } else if (a instanceof CheckingAccount ca) {
                lines.add(String.format(Locale.US, "CHECKING,%s,%s,%.2f,%s,%s,%.2f",
                        ca.getAccountNumber(), ca.getOwnerUsername(), ca.getBalance(),
                        ca.getStatus(), ca.getCreatedAt(), ca.getOverdraftLimit()));
            }
        }
        CsvStorageUtil.writeCsv(filePath, lines);
    }

    @Override
    public synchronized void save(Account account) throws BankException {
        for (int i = 0; i < cache.size(); i++) {
            if (cache.get(i).getAccountNumber().equalsIgnoreCase(account.getAccountNumber())) {
                cache.set(i, account);
                persist();
                return;
            }
        }
        cache.add(account);
        persist();
    }

    @Override
    public synchronized Account findByAccountNumber(String accountNumber) {
        if (accountNumber == null) return null;
        return cache.stream().filter(a -> a.getAccountNumber().equalsIgnoreCase(accountNumber)).findFirst().orElse(null);
    }

    @Override
    public synchronized List<Account> findByOwner(String username) {
        if (username == null) return List.of();
        return cache.stream().filter(a -> a.getOwnerUsername().equalsIgnoreCase(username)).toList();
    }

    @Override
    public synchronized List<Account> findAll() {
        return new ArrayList<>(cache);
    }
}
