package com.repository;

import com.exception.BankException;
import com.util.AppLogger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Configurable JDBC connection, schema bootstrap, and query/update helpers.
 */
public class DatabaseConnection {
    private static final Properties fileProps = loadProperties();

    @FunctionalInterface
    interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private static Properties loadProperties() {
        Properties props = new Properties();
        Path configPath = Paths.get("config", "db.properties");
        if (Files.exists(configPath)) {
            try (InputStream in = Files.newInputStream(configPath)) {
                props.load(in);
            } catch (IOException e) {
                AppLogger.warn("Could not read config/db.properties", e);
            }
        }
        return props;
    }

    private static String cfg(String sysProp, String envVar, String propKey, String fallback) {
        String val = System.getProperty(sysProp);
        if (val != null && !val.isBlank()) return val.trim();
        val = System.getenv(envVar);
        if (val != null && !val.isBlank()) return val.trim();
        val = fileProps.getProperty(propKey);
        return (val != null && !val.isBlank()) ? val.trim() : fallback;
    }

    public static String getUrl() {
        return cfg("bank.db.url", "BANK_DB_URL", "db.url", "jdbc:mysql://localhost:3306/bank_db");
    }

    public static Connection getConnection() throws SQLException {
        String driver = cfg("bank.db.driver", "BANK_DB_DRIVER", "db.driver", "com.mysql.cj.jdbc.Driver");
        try {
            Class.forName(driver);
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC Driver not found on classpath: " + driver
                    + ". Place the driver JAR in lib/ or run in default FILE mode.", e);
        }
        return DriverManager.getConnection(
                getUrl(),
                cfg("bank.db.user", "BANK_DB_USER", "db.user", "root"),
                cfg("bank.db.password", "BANK_DB_PASSWORD", "db.password", "password"));
    }

    public static void initializeSchema() throws BankException {
        Path schemaPath = Paths.get("sql", "schema.sql");
        if (!Files.exists(schemaPath)) {
            throw new BankException("Missing database schema script at " + schemaPath.toAbsolutePath());
        }
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            String rawSql = Files.readString(schemaPath, StandardCharsets.UTF_8);
            StringBuilder cleanSql = new StringBuilder();
            for (String line : rawSql.split("\n")) {
                if (!line.trim().startsWith("--") && !line.trim().isEmpty()) {
                    cleanSql.append(line).append('\n');
                }
            }
            for (String part : cleanSql.toString().split(";")) {
                if (!part.trim().isEmpty()) stmt.execute(part.trim());
            }
            AppLogger.debug("JDBC schema initialized against " + getUrl());
        } catch (IOException | SQLException e) {
            throw new BankException("Failed to initialize JDBC database schema: " + e.getMessage(), e);
        }
    }

    static <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
        List<T> list = new ArrayList<>();
        try (Connection conn = getConnection(); PreparedStatement ps = prepare(conn, sql, params); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) list.add(mapper.map(rs));
        } catch (SQLException e) {
            AppLogger.warn("JDBC query error: " + sql, e);
        }
        return list;
    }

    static <T> T queryOne(String sql, RowMapper<T> mapper, Object... params) {
        List<T> results = query(sql, mapper, params);
        return results.isEmpty() ? null : results.get(0);
    }

    static void execute(String sql, Object... params) throws BankException {
        try (Connection conn = getConnection(); PreparedStatement ps = prepare(conn, sql, params)) {
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new BankException("JDBC write failed: " + e.getMessage(), e);
        }
    }

    static int queryNextId(String sql) {
        Integer id = queryOne(sql, rs -> Math.max(1, rs.getInt(1)));
        return id != null ? id : 1;
    }

    private static PreparedStatement prepare(Connection conn, String sql, Object... params) throws SQLException {
        PreparedStatement ps = conn.prepareStatement(sql);
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
        return ps;
    }
}
