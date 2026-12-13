package com.repository;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.AlertStatus;
import com.model.FraudAlert;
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

public class FileFraudAlertRepository implements FraudAlertRepository {
    private final String filePath;
    private final List<FraudAlert> cache = new ArrayList<>();
    private int nextId = 1;

    public FileFraudAlertRepository(String filePath) {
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
                if (parts.length < 8) {
                    AppLogger.warn("Skipping malformed fraud alert record at line " + lineNumber + " in " + filePath);
                    continue;
                }
                try {
                    int id = Integer.parseInt(parts[0]);
                    String accNo = parts[1];
                    int txnId = Integer.parseInt(parts[2]);
                    double amount = Double.parseDouble(parts[3]);
                    String reason = CsvStorageUtil.unescape(parts[4]);
                    RiskLevel level = RiskLevel.valueOf(parts[5]);
                    AlertStatus status = AlertStatus.valueOf(parts[6]);
                    LocalDateTime time = LocalDateTime.parse(parts[7]);

                    cache.add(new FraudAlert(id, accNo, txnId, amount, reason, level, status, time));
                    if (id >= nextId) nextId = id + 1;
                } catch (RuntimeException e) {
                    AppLogger.warn("Skipping corrupted alert line " + lineNumber + " in " + filePath, e);
                }
            }
        } catch (IOException e) {
            AppLogger.warn("Could not read fraud alerts file: " + filePath, e);
        }
    }

    private synchronized void persist() throws BankException {
        Path path = CsvStorageUtil.ensureFileExists(filePath);
        if (path == null) {
            throw new BankException("Unable to access fraud alerts storage file: " + filePath);
        }
        try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8))) {
            for (FraudAlert fa : cache) {
                writer.println(String.format(Locale.US, "%d,%s,%d,%.2f,%s,%s,%s,%s",
                        fa.getAlertId(), fa.getAccountNumber(), fa.getTransactionId(), fa.getAmount(),
                        CsvStorageUtil.escape(fa.getReason()), fa.getRiskLevel(), fa.getStatus(), fa.getTimestamp()));
            }
        } catch (IOException e) {
            throw new BankException("Failed to persist alerts to file: " + e.getMessage(), e);
        }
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
        for (FraudAlert fa : cache) {
            if (fa.getAlertId() == alertId) return fa;
        }
        return null;
    }

    @Override
    public synchronized List<FraudAlert> findByAccountNumber(String accountNumber) {
        List<FraudAlert> res = new ArrayList<>();
        if (accountNumber == null) return res;
        for (FraudAlert fa : cache) {
            if (fa.getAccountNumber().equalsIgnoreCase(accountNumber)) {
                res.add(fa);
            }
        }
        return res;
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
