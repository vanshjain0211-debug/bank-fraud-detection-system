package com.util;

import com.exception.BankException;
import com.exception.InvalidTransactionException;

/**
 * Shared input validation utilities for credentials, names, and amounts.
 */
public final class ValidationUtil {
    private ValidationUtil() {}

    public static void validateCredentials(String username, String password) throws BankException {
        if (username == null || username.trim().length() < 3 || username.trim().matches(".*[\\s,\\r\\n].*")) {
            throw new BankException("Username must be at least 3 characters with no spaces or commas.");
        }
        if (password == null || password.trim().length() < 4 || password.matches(".*[,\\r\\n].*")) {
            throw new BankException("Password must be at least 4 non-whitespace characters with no commas.");
        }
    }

    public static void validateName(String name) throws BankException {
        if (name == null || name.trim().isEmpty() || name.matches(".*[,\\r\\n].*")) {
            throw new BankException("Full name cannot be blank or contain commas.");
        }
    }

    public static void validateNonBlank(String value, String fieldName) throws BankException {
        if (value == null || value.trim().isEmpty()) {
            throw new BankException(fieldName + " cannot be blank.");
        }
    }

    public static void validatePositiveAmount(double amount, String operation) throws InvalidTransactionException {
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new InvalidTransactionException(operation + " amount must be a finite number strictly greater than zero.");
        }
    }

    public static void validateNonNegativeAmount(double amount, String operation) throws InvalidTransactionException {
        if (!Double.isFinite(amount) || amount < 0) {
            throw new InvalidTransactionException(operation + " amount must be a finite non-negative number.");
        }
    }
}
