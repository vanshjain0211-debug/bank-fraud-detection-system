package com.repository;

import com.exception.BankException;
import com.model.Admin;
import com.model.Customer;
import com.model.User;
import com.util.AppLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FileUserRepository implements UserRepository {
    private final String filePath;
    private final List<User> cache = new ArrayList<>();

    public FileUserRepository(String filePath) {
        this.filePath = filePath;
        CsvStorageUtil.loadCsv(filePath, 4, parts -> {
            if ("Admin".equalsIgnoreCase(parts[0])) {
                cache.add(new Admin(CsvStorageUtil.unescape(parts[3]), parts[1], parts[2]));
            } else if ("Customer".equalsIgnoreCase(parts[0])) {
                String custId = parts.length > 4 && !parts[4].isBlank() ? parts[4] : "CUS001";
                double income = parts.length > 5 && !parts[5].isBlank() ? Double.parseDouble(parts[5]) : 0.0;
                double turnover = parts.length > 6 && !parts[6].isBlank() ? Double.parseDouble(parts[6]) : 0.0;
                if (!Double.isFinite(income) || income < 0 || !Double.isFinite(turnover) || turnover < 0) {
                    throw new IllegalArgumentException("Invalid customer financial profile values");
                }
                cache.add(new Customer(custId, CsvStorageUtil.unescape(parts[3]), parts[1], parts[2], income, turnover));
            }
        });
        if (findByUsername("admin") == null) {
            try {
                save(new Admin("System Admin", "admin", "admin123"));
            } catch (BankException e) {
                AppLogger.warn("Failed to create default admin user", e);
            }
        }
    }

    private void persist() throws BankException {
        List<String> lines = new ArrayList<>();
        for (User u : cache) {
            if (u instanceof Customer c) {
                lines.add(String.format(Locale.US, "%s,%s,%s,%s,%s,%.2f,%.2f",
                        u.getRole(), u.getUsername(), u.getStoredPassword(),
                        CsvStorageUtil.escape(u.getName()), c.getCustomerId(),
                        c.getDeclaredMonthlyIncome(), c.getExpectedMonthlyTurnover()));
            } else {
                lines.add(String.format("%s,%s,%s,%s,",
                        u.getRole(), u.getUsername(), u.getStoredPassword(),
                        CsvStorageUtil.escape(u.getName())));
            }
        }
        CsvStorageUtil.writeCsv(filePath, lines);
    }

    @Override
    public synchronized void save(User user) throws BankException {
        for (int i = 0; i < cache.size(); i++) {
            if (cache.get(i).getUsername().equalsIgnoreCase(user.getUsername())) {
                cache.set(i, user);
                persist();
                return;
            }
        }
        cache.add(user);
        persist();
    }

    @Override
    public synchronized User findByUsername(String username) {
        if (username == null) return null;
        return cache.stream().filter(u -> u.getUsername().equalsIgnoreCase(username)).findFirst().orElse(null);
    }

    @Override
    public synchronized List<User> findAll() {
        return new ArrayList<>(cache);
    }
}
