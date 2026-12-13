package com.util;

import com.exception.BankException;
import com.exception.InvalidTransactionException;

/**
 * Shared input validation utilities for credentials, identifiers, and monetary amounts.
 */
public class ValidationUtil {

    public static void validateCredentials(String username, String password) throws BankException {
        if (username == null || username.trim().isEmpty()) {
            throw new BankException("Username cannot be empty.");
        }
        String trimmedUser = username.trim();
        if (trimmedUser.length() < 3) {
            throw new BankException("Username must be at least 3 characters long.");
        }
        if (trimmedUser.contains(",") || trimmedUser.contains("\n") || trimmedUser.contains("\r") || trimmedUser.contains(" ")) {
            throw new BankException("Username cannot contain spaces, commas, or line breaks.");
        }
        if (password == null || password.trim().length() < 4) {
            throw new BankException("Password must be at least 4 non-whitespace characters long.");
        }
        if (password.contains(",") || password.contains("\n") || password.contains("\r")) {
            throw new BankException("Password cannot contain commas or line breaks.");
        }
    }

    public static void validateName(String name) throws BankException {
        if (name == null || name.trim().isEmpty()) {
            throw new BankException("Full name cannot be blank.");
        }
        if (name.contains("\n") || name.contains("\r")) {
            throw new BankException("Full name cannot contain line breaks.");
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
