package com.util;

/**
 * Lightweight diagnostic logger controlled by -Dbank.debug=true or BANK_DEBUG=true.
 */
public final class AppLogger {
    private static volatile boolean debug =
            Boolean.parseBoolean(System.getProperty("bank.debug", System.getenv().getOrDefault("BANK_DEBUG", "false")));

    private AppLogger() {}

    public static void setDebugEnabled(boolean enabled) { debug = enabled; }

    public static void debug(String msg) {
        if (debug) System.err.println("[DEBUG] " + msg);
    }

    public static void warn(String msg) {
        System.err.println("[WARN] " + msg);
    }

    public static void warn(String msg, Throwable err) {
        System.err.println("[WARN] " + msg + (err != null ? " (" + err.getMessage() + ")" : ""));
        if (debug && err != null) err.printStackTrace(System.err);
    }
}
