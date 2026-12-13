package com.repository;

import com.exception.BankException;
import com.model.Transaction;
import com.model.TransactionType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FileTransactionRepository implements TransactionRepository {
    private final String filePath;
    private final List<Transaction> cache = new ArrayList<>();
    private int nextId = 1;

    public FileTransactionRepository(String filePath) {
        this.filePath = filePath;
        CsvStorageUtil.loadCsv(filePath, 7, parts -> {
            int id = Integer.parseInt(parts[0]);
            Transaction t = new Transaction(id, parts[1], TransactionType.valueOf(parts[2]),
                    Double.parseDouble(parts[3]), Double.parseDouble(parts[4]),
                    parts[5], LocalDateTime.parse(parts[6]));
            cache.add(t);
            if (id >= nextId) nextId = id + 1;
        });
    }

    @Override
    public synchronized void save(Transaction transaction) throws BankException {
        cache.add(transaction);
        if (transaction.getId() >= nextId) nextId = transaction.getId() + 1;
        List<String> lines = new ArrayList<>();
        for (Transaction t : cache) {
            lines.add(String.format(Locale.US, "%d,%s,%s,%.2f,%.2f,%s,%s",
                    t.getId(), t.getAccountNumber(), t.getType(), t.getAmount(),
                    t.getBalanceAfter(), t.getRelatedAccount(), t.getTimestamp()));
        }
        CsvStorageUtil.writeCsv(filePath, lines);
    }

    @Override
    public synchronized List<Transaction> findByAccountNumber(String accountNumber) {
        if (accountNumber == null) return List.of();
        return cache.stream().filter(t -> t.getAccountNumber().equalsIgnoreCase(accountNumber)).toList();
    }

    @Override
    public synchronized List<Transaction> findAll() {
        return new ArrayList<>(cache);
    }

    @Override
    public synchronized int getNextId() {
        return nextId++;
    }
}
