package com.repository;

import com.exception.BankException;
import com.model.Admin;
import com.model.Customer;
import com.model.User;
import com.util.AppLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC implementation of {@link UserRepository}.
 */
public class JdbcUserRepository implements UserRepository {

    public JdbcUserRepository() {
        ensureDefaultAdmin();
    }

    private void ensureDefaultAdmin() {
        try {
            if (findByUsername("admin") == null) {
                save(new Admin("System Admin", "admin", "admin123"));
            }
        } catch (BankException e) {
            AppLogger.warn("Failed to seed default admin in JDBC user repository", e);
        }
    }

    private User mapRow(ResultSet rs) throws SQLException {
        String role = rs.getString("role");
        String uname = rs.getString("username");
        String pass = rs.getString("password");
        String name = rs.getString("name");
        if ("Admin".equalsIgnoreCase(role)) {
            return new Admin(name, uname, pass);
        }
        String custId = rs.getString("customer_id");
        return new Customer(custId, name, uname, pass);
    }

    @Override
    public synchronized void save(User user) throws BankException {
        User existing = findByUsername(user.getUsername());
        String customerId = (user instanceof Customer cust) ? cust.getCustomerId() : "";
        if (existing == null) {
            String sql = "INSERT INTO users (username, password, name, role, customer_id) VALUES (?, ?, ?, ?, ?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, user.getUsername());
                ps.setString(2, user.getStoredPassword());
                ps.setString(3, user.getName());
                ps.setString(4, user.getRole());
                ps.setString(5, customerId);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new BankException("Failed to insert user via JDBC: " + e.getMessage(), e);
            }
        } else {
            String sql = "UPDATE users SET password = ?, name = ?, role = ?, customer_id = ? WHERE LOWER(username) = LOWER(?)";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, user.getStoredPassword());
                ps.setString(2, user.getName());
                ps.setString(3, user.getRole());
                ps.setString(4, customerId);
                ps.setString(5, user.getUsername());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new BankException("Failed to update user via JDBC: " + e.getMessage(), e);
            }
        }
    }

    @Override
    public User findByUsername(String username) {
        if (username == null) return null;
        String sql = "SELECT * FROM users WHERE LOWER(username) = LOWER(?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error finding user " + username, e);
        }
        return null;
    }

    @Override
    public List<User> findAll() {
        List<User> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM users");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        } catch (SQLException e) {
            AppLogger.warn("JDBC error listing users", e);
        }
        return list;
    }
}
