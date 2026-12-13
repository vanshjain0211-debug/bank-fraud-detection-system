package com.repository;

import com.exception.BankException;
import com.util.AppLogger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/**
 * Configurable JDBC connection and schema initialization helper.
 * Reads configuration from system properties (-Dbank.db.*), environment variables (BANK_DB_*),
 * or optional config/db.properties before falling back to local defaults.
 */
public class DatabaseConnection {
    private static final String DEFAULT_URL = "jdbc:mysql://localhost:3306/bank_db";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "password";
    private static final String DEFAULT_DRIVER = "com.mysql.cj.jdbc.Driver";

    private static final Properties fileProps = loadProperties();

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

    private static String resolveConfig(String sysProp, String envVar, String propKey, String fallback) {
        String val = System.getProperty(sysProp);
        if (val != null && !val.isBlank()) return val.trim();
        val = System.getenv(envVar);
        if (val != null && !val.isBlank()) return val.trim();
        val = fileProps.getProperty(propKey);
        if (val != null && !val.isBlank()) return val.trim();
        return fallback;
    }

    public static String getUrl() {
        return resolveConfig("bank.db.url", "BANK_DB_URL", "db.url", DEFAULT_URL);
    }

    public static Connection getConnection() throws SQLException {
        String driver = resolveConfig("bank.db.driver", "BANK_DB_DRIVER", "db.driver", DEFAULT_DRIVER);
        try {
            Class.forName(driver);
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC Driver not found on classpath: " + driver
                    + ". Place the driver JAR in lib/ or run in default FILE mode.", e);
        }
        String url = getUrl();
        String user = resolveConfig("bank.db.user", "BANK_DB_USER", "db.user", DEFAULT_USER);
        String password = resolveConfig("bank.db.password", "BANK_DB_PASSWORD", "db.password", DEFAULT_PASSWORD);
        return DriverManager.getConnection(url, user, password);
    }

    public static void initializeSchema() throws BankException {
        Path schemaPath = Paths.get("sql", "schema.sql");
        if (!Files.exists(schemaPath)) {
            throw new BankException("Missing database schema script at " + schemaPath.toAbsolutePath());
        }
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            String rawSql = Files.readString(schemaPath, StandardCharsets.UTF_8);
            StringBuilder cleanSql = new StringBuilder();
            for (String line : rawSql.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("--") && !trimmed.isEmpty()) {
                    cleanSql.append(line).append('\n');
                }
            }
            for (String statement : cleanSql.toString().split(";")) {
                String sql = statement.trim();
                if (!sql.isEmpty()) {
                    stmt.execute(sql);
                }
            }
            AppLogger.debug("JDBC schema initialized against " + getUrl());
        } catch (IOException | SQLException e) {
            throw new BankException("Failed to initialize JDBC database schema: " + e.getMessage(), e);
        }
    }
}
