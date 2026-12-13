package com.repository;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.AlertStatus;
import com.model.FraudAlert;
import com.util.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC implementation of {@link FraudAlertRepository}.
 */
public class JdbcFraudAlertRepository implements FraudAlertRepository {
    private int nextId = 1;

    public JdbcFraudAlertRepository() {
        initNextId();
    }

    private synchronized void initNextId() {
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(MAX(alert_id), 0) + 1 FROM fraud_alerts");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                nextId = Math.max(1, rs.getInt(1));
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error initializing alert ID sequence", e);
        }
    }

    private FraudAlert mapRow(ResultSet rs) throws SQLException {
        int id = rs.getInt("alert_id");
        String accNo = rs.getString("account_number");
        int txnId = rs.getInt("transaction_id");
        double amount = rs.getDouble("amount");
        String reason = rs.getString("reason");
        RiskLevel risk = RiskLevel.valueOf(rs.getString("risk_level"));
        AlertStatus status = AlertStatus.valueOf(rs.getString("status"));
        LocalDateTime time = LocalDateTime.parse(rs.getString("timestamp"));
        return new FraudAlert(id, accNo, txnId, amount, reason, risk, status, time);
    }

    @Override
    public synchronized void save(FraudAlert alert) throws BankException {
        FraudAlert existing = findById(alert.getAlertId());
        if (existing == null) {
            String sql = "INSERT INTO fraud_alerts (alert_id, account_number, transaction_id, amount, reason, risk_level, status, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, alert.getAlertId());
                ps.setString(2, alert.getAccountNumber());
                ps.setInt(3, alert.getTransactionId());
                ps.setDouble(4, alert.getAmount());
                ps.setString(5, alert.getReason());
                ps.setString(6, alert.getRiskLevel().name());
                ps.setString(7, alert.getStatus().name());
                ps.setString(8, alert.getTimestamp().toString());
                ps.executeUpdate();
                if (alert.getAlertId() >= nextId) {
                    nextId = alert.getAlertId() + 1;
                }
            } catch (SQLException e) {
                throw new BankException("Failed to insert fraud alert via JDBC: " + e.getMessage(), e);
            }
        } else {
            String sql = "UPDATE fraud_alerts SET account_number = ?, transaction_id = ?, amount = ?, reason = ?, risk_level = ?, status = ?, timestamp = ? WHERE alert_id = ?";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, alert.getAccountNumber());
                ps.setInt(2, alert.getTransactionId());
                ps.setDouble(3, alert.getAmount());
                ps.setString(4, alert.getReason());
                ps.setString(5, alert.getRiskLevel().name());
                ps.setString(6, alert.getStatus().name());
                ps.setString(7, alert.getTimestamp().toString());
                ps.setInt(8, alert.getAlertId());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new BankException("Failed to update fraud alert via JDBC: " + e.getMessage(), e);
            }
        }
    }

    @Override
    public FraudAlert findById(int alertId) {
        String sql = "SELECT * FROM fraud_alerts WHERE alert_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, alertId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error finding fraud alert #" + alertId, e);
        }
        return null;
    }

    @Override
    public List<FraudAlert> findByAccountNumber(String accountNumber) {
        List<FraudAlert> list = new ArrayList<>();
        if (accountNumber == null) return list;
        String sql = "SELECT * FROM fraud_alerts WHERE LOWER(account_number) = LOWER(?) ORDER BY alert_id";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, accountNumber);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error finding fraud alerts for " + accountNumber, e);
        }
        return list;
    }

    @Override
    public List<FraudAlert> findAll() {
        List<FraudAlert> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM fraud_alerts ORDER BY alert_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error listing fraud alerts", e);
        }
        return list;
    }

    @Override
    public synchronized int getNextId() {
        return nextId++;
    }
}
