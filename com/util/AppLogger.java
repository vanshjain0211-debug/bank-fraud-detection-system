package com.util;

/**
 * Lightweight diagnostic logger controlled by -Dbank.debug=true or BANK_DEBUG=true.
 */
public final class AppLogger {
    private static volatile boolean debugEnabled =
            Boolean.parseBoolean(System.getProperty("bank.debug", System.getenv().getOrDefault("BANK_DEBUG", "false")));

    private AppLogger() {}

    public static void setDebugEnabled(boolean enabled) {
        debugEnabled = enabled;
    }

    public static boolean isDebugEnabled() {
        return debugEnabled;
    }

    public static void debug(String message) {
        if (debugEnabled) {
            System.err.println("[DEBUG] " + message);
        }
    }

    public static void warn(String message) {
        System.err.println("[WARN] " + message);
    }

    public static void warn(String message, Throwable error) {
        System.err.println("[WARN] " + message + (error != null ? " (" + error.getMessage() + ")" : ""));
        if (debugEnabled && error != null) {
            error.printStackTrace(System.err);
        }
    }
}
