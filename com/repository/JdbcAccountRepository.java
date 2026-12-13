package com.repository;

import com.exception.BankException;
import com.model.Account;
import com.model.AccountStatus;
import com.model.CheckingAccount;
import com.model.SavingsAccount;
import com.util.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC implementation of {@link AccountRepository}.
 */
public class JdbcAccountRepository implements AccountRepository {

    private Account mapRow(ResultSet rs) throws SQLException {
        String accNo = rs.getString("account_number");
        String owner = rs.getString("owner_username");
        double balance = rs.getDouble("balance");
        AccountStatus status = AccountStatus.valueOf(rs.getString("status"));
        LocalDateTime createdAt = LocalDateTime.parse(rs.getString("created_at"));
        String type = rs.getString("account_type");
        if ("SAVINGS".equalsIgnoreCase(type)) {
            double minBal = rs.getDouble("minimum_balance");
            double rate = rs.getDouble("interest_rate");
            return new SavingsAccount(accNo, owner, balance, status, createdAt, minBal, rate);
        }
        double overdraft = rs.getDouble("overdraft_limit");
        return new CheckingAccount(accNo, owner, balance, status, createdAt, overdraft);
    }

    private void bindAccountTypeFields(PreparedStatement ps, int startIndex, Account account) throws SQLException {
        if (account instanceof SavingsAccount sa) {
            ps.setDouble(startIndex, sa.getMinimumBalance());
            ps.setDouble(startIndex + 1, sa.getInterestRate());
            ps.setDouble(startIndex + 2, 0.0);
        } else if (account instanceof CheckingAccount ca) {
            ps.setDouble(startIndex, 0.0);
            ps.setDouble(startIndex + 1, 0.0);
            ps.setDouble(startIndex + 2, ca.getOverdraftLimit());
        } else {
            ps.setDouble(startIndex, 0.0);
            ps.setDouble(startIndex + 1, 0.0);
            ps.setDouble(startIndex + 2, 0.0);
        }
    }

    @Override
    public synchronized void save(Account account) throws BankException {
        Account existing = findByAccountNumber(account.getAccountNumber());
        if (existing == null) {
            String sql = "INSERT INTO accounts (account_number, owner_username, balance, status, created_at, account_type, minimum_balance, interest_rate, overdraft_limit) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, account.getAccountNumber());
                ps.setString(2, account.getOwnerUsername());
                ps.setDouble(3, account.getBalance());
                ps.setString(4, account.getStatus().name());
                ps.setString(5, account.getCreatedAt().toString());
                ps.setString(6, account.getAccountType());
                bindAccountTypeFields(ps, 7, account);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new BankException("Failed to insert account via JDBC: " + e.getMessage(), e);
            }
        } else {
            String sql = "UPDATE accounts SET owner_username = ?, balance = ?, status = ?, created_at = ?, account_type = ?, minimum_balance = ?, interest_rate = ?, overdraft_limit = ? WHERE LOWER(account_number) = LOWER(?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, account.getOwnerUsername());
                ps.setDouble(2, account.getBalance());
                ps.setString(3, account.getStatus().name());
                ps.setString(4, account.getCreatedAt().toString());
                ps.setString(5, account.getAccountType());
                bindAccountTypeFields(ps, 6, account);
                ps.setString(9, account.getAccountNumber());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new BankException("Failed to update account via JDBC: " + e.getMessage(), e);
            }
        }
    }

    @Override
    public Account findByAccountNumber(String accountNumber) {
        if (accountNumber == null) return null;
        String sql = "SELECT * FROM accounts WHERE LOWER(account_number) = LOWER(?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, accountNumber);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error finding account " + accountNumber, e);
        }
        return null;
    }

    @Override
    public List<Account> findByOwner(String username) {
        List<Account> list = new ArrayList<>();
        if (username == null) return list;
        String sql = "SELECT * FROM accounts WHERE LOWER(owner_username) = LOWER(?) ORDER BY account_number";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error finding accounts for owner " + username, e);
        }
        return list;
    }

    @Override
    public List<Account> findAll() {
        List<Account> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM accounts ORDER BY account_number");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error listing accounts", e);
        }
        return list;
    }
}
