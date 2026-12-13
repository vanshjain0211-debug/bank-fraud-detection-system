package com.repository;

import com.exception.BankException;
import com.util.AppLogger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Shared CSV file bootstrap, reading, and writing utilities for file-backed repositories.
 */
final class CsvStorageUtil {
    private CsvStorageUtil() {}

    @FunctionalInterface
    interface RowParser {
        void parse(String[] parts);
    }

    static Path ensureFileExists(String filePath) {
        Path path = Paths.get(filePath);
        if (!Files.exists(path)) {
            try {
                if (path.getParent() != null) Files.createDirectories(path.getParent());
                Files.createFile(path);
            } catch (IOException e) {
                AppLogger.warn("Could not initialize storage file " + filePath, e);
                return null;
            }
        }
        return path;
    }

    static void loadCsv(String filePath, int minColumns, RowParser parser) {
        Path path = ensureFileExists(filePath);
        if (path == null) return;

        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split(",", -1);
                if (parts.length < minColumns) {
                    AppLogger.warn("Skipping malformed record at line " + lineNo + " in " + filePath);
                    continue;
                }
                try {
                    parser.parse(parts);
                } catch (RuntimeException e) {
                    AppLogger.warn("Skipping corrupted line " + lineNo + " in " + filePath, e);
                }
            }
        } catch (IOException e) {
            AppLogger.warn("Could not read file: " + filePath, e);
        }
    }

    static void writeCsv(String filePath, List<String> lines) throws BankException {
        Path path = ensureFileExists(filePath);
        if (path == null) throw new BankException("Unable to access storage file: " + filePath);
        try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8))) {
            for (String line : lines) {
                writer.println(line);
            }
        } catch (IOException e) {
            throw new BankException("Failed to persist data to " + filePath + ": " + e.getMessage(), e);
        }
    }

    static String escape(String value) {
        if (value == null) return "";
        return value
                .replace("%", "%25")
                .replace(",", "%2C")
                .replace("\r", "%0D")
                .replace("\n", "%0A");
    }

    static String unescape(String value) {
        if (value == null || value.isEmpty() || value.indexOf('%') < 0) {
            return value == null ? "" : value;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            if (value.startsWith("%2C", i)) {
                sb.append(',');
                i += 2;
            } else if (value.startsWith("%0A", i)) {
                sb.append('\n');
                i += 2;
            } else if (value.startsWith("%0D", i)) {
                sb.append('\r');
                i += 2;
            } else if (value.startsWith("%25", i)) {
                sb.append('%');
                i += 2;
            } else {
                sb.append(value.charAt(i));
            }
        }
        return sb.toString();
    }
}
