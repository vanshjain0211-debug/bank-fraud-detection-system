package com.repository;

import com.exception.BankException;
import com.model.Transaction;
import com.model.TransactionType;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

public class JdbcTransactionRepository implements TransactionRepository {
    private int nextId;

    public JdbcTransactionRepository() {
        this.nextId = DatabaseConnection.queryNextId("SELECT COALESCE(MAX(id), 0) + 1 FROM transactions");
    }

    private Transaction mapRow(ResultSet rs) throws SQLException {
        return new Transaction(
                rs.getInt("id"),
                rs.getString("account_number"),
                TransactionType.valueOf(rs.getString("type")),
                rs.getDouble("amount"),
                rs.getDouble("balance_after"),
                rs.getString("related_account"),
                LocalDateTime.parse(rs.getString("timestamp")));
    }

    @Override
    public synchronized void save(Transaction t) throws BankException {
        DatabaseConnection.execute(
                "INSERT INTO transactions (id, account_number, type, amount, balance_after, related_account, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?)",
                t.getId(), t.getAccountNumber(), t.getType().name(), t.getAmount(),
                t.getBalanceAfter(), t.getRelatedAccount(), t.getTimestamp().toString());
        if (t.getId() >= nextId)
            nextId = t.getId() + 1;
    }

    @Override
    public List<Transaction> findByAccountNumber(String accountNumber) {
        if (accountNumber == null)
            return List.of();
        return DatabaseConnection.query("SELECT * FROM transactions WHERE LOWER(account_number) = LOWER(?) ORDER BY id",
                this::mapRow, accountNumber);
    }

    @Override
    public List<Transaction> findAll() {
        return DatabaseConnection.query("SELECT * FROM transactions ORDER BY id", this::mapRow);
    }

    @Override
    public synchronized int getNextId() {
        return nextId++;
    }
}
