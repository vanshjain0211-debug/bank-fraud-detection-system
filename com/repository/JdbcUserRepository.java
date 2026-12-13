package com.repository;

import com.exception.BankException;
import com.model.Admin;
import com.model.Customer;
import com.model.User;
import com.util.AppLogger;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class JdbcUserRepository implements UserRepository {

    public JdbcUserRepository() {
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
        return "Admin".equalsIgnoreCase(role)
                ? new Admin(name, uname, pass)
                : new Customer(rs.getString("customer_id"), name, uname, pass);
    }

    @Override
    public synchronized void save(User user) throws BankException {
        String customerId = (user instanceof Customer cust) ? cust.getCustomerId() : "";
        if (findByUsername(user.getUsername()) == null) {
            DatabaseConnection.execute(
                    "INSERT INTO users (username, password, name, role, customer_id) VALUES (?, ?, ?, ?, ?)",
                    user.getUsername(), user.getStoredPassword(), user.getName(), user.getRole(), customerId);
        } else {
            DatabaseConnection.execute(
                    "UPDATE users SET password = ?, name = ?, role = ?, customer_id = ? WHERE LOWER(username) = LOWER(?)",
                    user.getStoredPassword(), user.getName(), user.getRole(), customerId, user.getUsername());
        }
    }

    @Override
    public User findByUsername(String username) {
        if (username == null) return null;
        return DatabaseConnection.queryOne("SELECT * FROM users WHERE LOWER(username) = LOWER(?)", this::mapRow, username);
    }

    @Override
    public List<User> findAll() {
        return DatabaseConnection.query("SELECT * FROM users", this::mapRow);
    }
}
