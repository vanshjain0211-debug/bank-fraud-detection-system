package com.repository;

import com.exception.BankException;
import com.model.Admin;
import com.model.Customer;
import com.model.User;
import com.util.AppLogger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class FileUserRepository implements UserRepository {
    private final String filePath;
    private final List<User> cache = new ArrayList<>();

    public FileUserRepository(String filePath) {
        this.filePath = filePath;
        load();
        ensureDefaultAdmin();
    }

    private void ensureDefaultAdmin() {
        if (findByUsername("admin") == null) {
            Admin admin = new Admin("System Admin", "admin", "admin123");
            try {
                save(admin);
            } catch (BankException e) {
                AppLogger.warn("Failed to create default admin user", e);
            }
        }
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
                if (parts.length < 4) {
                    AppLogger.warn("Skipping malformed user record at line " + lineNumber + " in " + filePath);
                    continue;
                }
                String role = parts[0];
                String username = CsvStorageUtil.unescape(parts[1]);
                String password = CsvStorageUtil.unescape(parts[2]);
                String name = CsvStorageUtil.unescape(parts[3]);
                if ("Admin".equalsIgnoreCase(role)) {
                    cache.add(new Admin(name, username, password));
                } else if ("Customer".equalsIgnoreCase(role)) {
                    String custId = parts.length > 4 ? CsvStorageUtil.unescape(parts[4]) : "CUS001";
                    cache.add(new Customer(custId, name, username, password));
                }
            }
        } catch (IOException e) {
            AppLogger.warn("Could not read users file: " + filePath, e);
        }
    }

    private synchronized void persist() throws BankException {
        Path path = CsvStorageUtil.ensureFileExists(filePath);
        if (path == null) {
            throw new BankException("Unable to access users storage file: " + filePath);
        }
        try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8))) {
            for (User u : cache) {
                if (u instanceof Admin admin) {
                    writer.printf("Admin,%s,%s,%s,%n",
                            CsvStorageUtil.escape(admin.getUsername()),
                            CsvStorageUtil.escape(admin.getStoredPassword()),
                            CsvStorageUtil.escape(admin.getName()));
                } else if (u instanceof Customer cust) {
                    writer.printf("Customer,%s,%s,%s,%s%n",
                            CsvStorageUtil.escape(cust.getUsername()),
                            CsvStorageUtil.escape(cust.getStoredPassword()),
                            CsvStorageUtil.escape(cust.getName()),
                            CsvStorageUtil.escape(cust.getCustomerId()));
                }
            }
        } catch (IOException e) {
            throw new BankException("Failed to persist users to file: " + e.getMessage(), e);
        }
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
        for (User u : cache) {
            if (u.getUsername().equalsIgnoreCase(username)) {
                return u;
            }
        }
        return null;
    }

    @Override
    public synchronized List<User> findAll() {
        return new ArrayList<>(cache);
    }
}
