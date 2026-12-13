package com.repository;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.AlertStatus;
import com.model.FraudAlert;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

public class JdbcFraudAlertRepository implements FraudAlertRepository {
    private int nextId;

    public JdbcFraudAlertRepository() {
        this.nextId = DatabaseConnection.queryNextId("SELECT COALESCE(MAX(alert_id), 0) + 1 FROM fraud_alerts");
    }

    private FraudAlert mapRow(ResultSet rs) throws SQLException {
        return new FraudAlert(
                rs.getInt("alert_id"),
                rs.getString("account_number"),
                rs.getInt("transaction_id"),
                rs.getDouble("amount"),
                rs.getString("reason"),
                RiskLevel.valueOf(rs.getString("risk_level")),
                AlertStatus.valueOf(rs.getString("status")),
                LocalDateTime.parse(rs.getString("timestamp")));
    }

    @Override
    public synchronized void save(FraudAlert alert) throws BankException {
        if (findById(alert.getAlertId()) == null) {
            DatabaseConnection.execute(
                    "INSERT INTO fraud_alerts (alert_id, account_number, transaction_id, amount, reason, risk_level, status, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    alert.getAlertId(), alert.getAccountNumber(), alert.getTransactionId(), alert.getAmount(),
                    alert.getReason(), alert.getRiskLevel().name(), alert.getStatus().name(), alert.getTimestamp().toString());
            if (alert.getAlertId() >= nextId) nextId = alert.getAlertId() + 1;
        } else {
            DatabaseConnection.execute(
                    "UPDATE fraud_alerts SET account_number = ?, transaction_id = ?, amount = ?, reason = ?, risk_level = ?, status = ?, timestamp = ? WHERE alert_id = ?",
                    alert.getAccountNumber(), alert.getTransactionId(), alert.getAmount(), alert.getReason(),
                    alert.getRiskLevel().name(), alert.getStatus().name(), alert.getTimestamp().toString(), alert.getAlertId());
        }
    }

    @Override
    public FraudAlert findById(int alertId) {
        return DatabaseConnection.queryOne("SELECT * FROM fraud_alerts WHERE alert_id = ?", this::mapRow, alertId);
    }

    @Override
    public List<FraudAlert> findByAccountNumber(String accountNumber) {
        if (accountNumber == null) return List.of();
        return DatabaseConnection.query("SELECT * FROM fraud_alerts WHERE LOWER(account_number) = LOWER(?) ORDER BY alert_id", this::mapRow, accountNumber);
    }

    @Override
    public List<FraudAlert> findAll() {
        return DatabaseConnection.query("SELECT * FROM fraud_alerts ORDER BY alert_id", this::mapRow);
    }

    @Override
    public synchronized int getNextId() {
        return nextId++;
    }
}
