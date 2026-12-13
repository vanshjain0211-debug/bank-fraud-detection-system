package com.repository;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.AlertStatus;
import com.model.FraudAlert;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FileFraudAlertRepository implements FraudAlertRepository {
    private final String filePath;
    private final List<FraudAlert> cache = new ArrayList<>();
    private int nextId = 1;

    public FileFraudAlertRepository(String filePath) {
        this.filePath = filePath;
        CsvStorageUtil.loadCsv(filePath, 8, parts -> {
            int id = Integer.parseInt(parts[0]);
            FraudAlert alert = new FraudAlert(id, parts[1], Integer.parseInt(parts[2]),
                    Double.parseDouble(parts[3]), CsvStorageUtil.unescape(parts[4]),
                    RiskLevel.valueOf(parts[5]), AlertStatus.valueOf(parts[6]), LocalDateTime.parse(parts[7]));
            cache.add(alert);
            if (id >= nextId) nextId = id + 1;
        });
    }

    private void persist() throws BankException {
        List<String> lines = new ArrayList<>();
        for (FraudAlert fa : cache) {
            lines.add(String.format(Locale.US, "%d,%s,%d,%.2f,%s,%s,%s,%s",
                    fa.getAlertId(), fa.getAccountNumber(), fa.getTransactionId(), fa.getAmount(),
                    CsvStorageUtil.escape(fa.getReason()), fa.getRiskLevel(), fa.getStatus(), fa.getTimestamp()));
        }
        CsvStorageUtil.writeCsv(filePath, lines);
    }

    @Override
    public synchronized void save(FraudAlert alert) throws BankException {
        for (int i = 0; i < cache.size(); i++) {
            if (cache.get(i).getAlertId() == alert.getAlertId()) {
                cache.set(i, alert);
                persist();
                return;
            }
        }
        cache.add(alert);
        if (alert.getAlertId() >= nextId) nextId = alert.getAlertId() + 1;
        persist();
    }

    @Override
    public synchronized FraudAlert findById(int alertId) {
        return cache.stream().filter(fa -> fa.getAlertId() == alertId).findFirst().orElse(null);
    }

    @Override
    public synchronized List<FraudAlert> findByAccountNumber(String accountNumber) {
        if (accountNumber == null) return List.of();
        return cache.stream().filter(fa -> fa.getAccountNumber().equalsIgnoreCase(accountNumber)).toList();
    }

    @Override
    public synchronized List<FraudAlert> findAll() {
        return new ArrayList<>(cache);
    }

    @Override
    public synchronized int getNextId() {
        return nextId++;
    }
}
