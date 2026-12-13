package com.repository;

import com.exception.BankException;
import com.model.Account;
import com.model.AccountStatus;
import com.model.CheckingAccount;
import com.model.SavingsAccount;
import com.util.AppLogger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FileAccountRepository implements AccountRepository {
    private final String filePath;
    private final List<Account> cache = new ArrayList<>();

    public FileAccountRepository(String filePath) {
        this.filePath = filePath;
        load();
    }

    private synchronized void load() {
        cache.clear();
        Path path = CsvStorageUtil.ensureFileExists(filePath);
        if (path == null) {
            return;
        }

        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split(",", -1);
                if (parts.length < 6) {
                    AppLogger.warn("Skipping malformed account record at line " + lineNumber + " in " + filePath);
                    continue;
                }
                try {
                    String type = parts[0];
                    String accNo = parts[1];
                    String owner = parts[2];
                    double balance = Double.parseDouble(parts[3]);
                    AccountStatus status = AccountStatus.valueOf(parts[4]);
                    LocalDateTime createdAt = LocalDateTime.parse(parts[5]);

                    if ("SAVINGS".equalsIgnoreCase(type)) {
                        double minBal = parts.length > 6 ? Double.parseDouble(parts[6]) : SavingsAccount.DEFAULT_MIN_BALANCE;
                        double rate = parts.length > 7 ? Double.parseDouble(parts[7]) : SavingsAccount.DEFAULT_INTEREST_RATE;
                        cache.add(new SavingsAccount(accNo, owner, balance, status, createdAt, minBal, rate));
                    } else if ("CHECKING".equalsIgnoreCase(type)) {
                        double overdraft = parts.length > 6 ? Double.parseDouble(parts[6]) : CheckingAccount.DEFAULT_OVERDRAFT_LIMIT;
                        cache.add(new CheckingAccount(accNo, owner, balance, status, createdAt, overdraft));
                    }
                } catch (RuntimeException e) {
                    AppLogger.warn("Skipping corrupted account line " + lineNumber + " in " + filePath, e);
                }
            }
        } catch (IOException e) {
            AppLogger.warn("Could not read accounts file: " + filePath, e);
        }
    }

    private synchronized void persist() throws BankException {
        Path path = CsvStorageUtil.ensureFileExists(filePath);
        if (path == null) {
            throw new BankException("Unable to access accounts storage file: " + filePath);
        }
        try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8))) {
            for (Account a : cache) {
                if (a instanceof SavingsAccount sa) {
                    writer.println(String.format(Locale.US, "SAVINGS,%s,%s,%.2f,%s,%s,%.2f,%.4f",
                            sa.getAccountNumber(), sa.getOwnerUsername(), sa.getBalance(),
                            sa.getStatus(), sa.getCreatedAt(), sa.getMinimumBalance(), sa.getInterestRate()));
                } else if (a instanceof CheckingAccount ca) {
                    writer.println(String.format(Locale.US, "CHECKING,%s,%s,%.2f,%s,%s,%.2f",
                            ca.getAccountNumber(), ca.getOwnerUsername(), ca.getBalance(),
                            ca.getStatus(), ca.getCreatedAt(), ca.getOverdraftLimit()));
                }
            }
        } catch (IOException e) {
            throw new BankException("Failed to persist accounts to file: " + e.getMessage(), e);
        }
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
        for (Account a : cache) {
            if (a.getAccountNumber().equalsIgnoreCase(accountNumber)) {
                return a;
            }
        }
        return null;
    }

    @Override
    public synchronized List<Account> findByOwner(String username) {
        List<Account> result = new ArrayList<>();
        if (username == null) return result;
        for (Account a : cache) {
            if (a.getOwnerUsername().equalsIgnoreCase(username)) {
                result.add(a);
            }
        }
        return result;
    }

    @Override
    public synchronized List<Account> findAll() {
        return new ArrayList<>(cache);
    }
}
