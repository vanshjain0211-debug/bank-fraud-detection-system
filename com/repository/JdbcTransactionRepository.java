package com.repository;

import com.exception.BankException;
import com.model.Transaction;
import com.model.TransactionType;
import com.util.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC implementation of {@link TransactionRepository}.
 */
public class JdbcTransactionRepository implements TransactionRepository {
    private int nextId = 1;

    public JdbcTransactionRepository() {
        initNextId();
    }

    private synchronized void initNextId() {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(MAX(id), 0) + 1 FROM transactions");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                nextId = Math.max(1, rs.getInt(1));
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error initializing transaction ID sequence", e);
        }
    }

    private Transaction mapRow(ResultSet rs) throws SQLException {
        int id = rs.getInt("id");
        String accNo = rs.getString("account_number");
        TransactionType type = TransactionType.valueOf(rs.getString("type"));
        double amount = rs.getDouble("amount");
        double balanceAfter = rs.getDouble("balance_after");
        String related = rs.getString("related_account");
        LocalDateTime time = LocalDateTime.parse(rs.getString("timestamp"));
        return new Transaction(id, accNo, type, amount, balanceAfter, related, time);
    }

    @Override
    public synchronized void save(Transaction transaction) throws BankException {
        String sql = "INSERT INTO transactions (id, account_number, type, amount, balance_after, related_account, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, transaction.getId());
            ps.setString(2, transaction.getAccountNumber());
            ps.setString(3, transaction.getType().name());
            ps.setDouble(4, transaction.getAmount());
            ps.setDouble(5, transaction.getBalanceAfter());
            ps.setString(6, transaction.getRelatedAccount());
            ps.setString(7, transaction.getTimestamp().toString());
            ps.executeUpdate();
            if (transaction.getId() >= nextId) {
                nextId = transaction.getId() + 1;
            }
        } catch (SQLException e) {
            throw new BankException("Failed to insert transaction via JDBC: " + e.getMessage(), e);
        }
    }

    @Override
    public List<Transaction> findByAccountNumber(String accountNumber) {
        List<Transaction> list = new ArrayList<>();
        if (accountNumber == null) return list;
        String sql = "SELECT * FROM transactions WHERE LOWER(account_number) = LOWER(?) ORDER BY id";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, accountNumber);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error finding transactions for " + accountNumber, e);
        }
        return list;
    }

    @Override
    public List<Transaction> findAll() {
        List<Transaction> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM transactions ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error listing transactions", e);
        }
        return list;
    }

    @Override
    public synchronized int getNextId() {
        return nextId++;
    }
}
