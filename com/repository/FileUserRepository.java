package com.repository;

import com.exception.BankException;
import com.model.Admin;
import com.model.Customer;
import com.model.User;
import com.util.AppLogger;

import java.util.ArrayList;
import java.util.List;

public class FileUserRepository implements UserRepository {
    private final String filePath;
    private final List<User> cache = new ArrayList<>();

    public FileUserRepository(String filePath) {
        this.filePath = filePath;
        CsvStorageUtil.loadCsv(filePath, 4, parts -> {
            if ("Admin".equalsIgnoreCase(parts[0])) {
                cache.add(new Admin(parts[3], parts[1], parts[2]));
            } else if ("Customer".equalsIgnoreCase(parts[0])) {
                String custId = parts.length > 4 ? parts[4] : "CUS001";
                cache.add(new Customer(custId, parts[3], parts[1], parts[2]));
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
            String custId = (u instanceof Customer c) ? c.getCustomerId() : "";
            lines.add(String.format("%s,%s,%s,%s,%s",
                    u.getRole(), u.getUsername(), u.getStoredPassword(), CsvStorageUtil.escape(u.getName()), custId));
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
