package com.repository;

import com.util.AppLogger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Shared CSV file bootstrap and escaping utilities for file-backed repositories.
 */
final class CsvStorageUtil {
    private CsvStorageUtil() {}

    static Path ensureFileExists(String filePath) {
        Path path = Paths.get(filePath);
        if (!Files.exists(path)) {
            try {
                if (path.getParent() != null) {
                    Files.createDirectories(path.getParent());
                }
                Files.createFile(path);
            } catch (IOException e) {
                AppLogger.warn("Could not initialize storage file " + filePath, e);
                return null;
            }
        }
        return path;
    }

    static String escape(String value) {
        return value == null ? "" : value.replace(",", ";");
    }

    static String unescape(String value) {
        return value == null ? "" : value.replace(";", ",");
    }
}
