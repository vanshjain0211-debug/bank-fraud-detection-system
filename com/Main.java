package com;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.*;
import com.repository.PersistenceMode;
import com.service.Bank;
import com.util.AppLogger;

import java.util.ArrayList;
import java.util.Map;
import java.util.Scanner;

public class Main {
    private static final Scanner scanner = new Scanner(System.in);
    private static Bank bank;

    public static void main(String[] args) {
        PersistenceMode mode = resolveMode(args);
        String dataDir = resolveDataDir(args);
        if (hasFlag(args, "--debug")) {
            AppLogger.setDebugEnabled(true);
        }

        try {
            bank = new Bank(mode, dataDir);
        } catch (RuntimeException e) {
            System.err.println("❌ Startup Error: " + e.getMessage());
            System.exit(1);
            return;
        }

        System.out.println("=================================================");
        System.out.println("   🏛️  BANKING & FRAUD DETECTION SYSTEM (v2.0)   ");
        System.out.println("=================================================");
        System.out.println("Default Admin Login: admin / admin123");
        String displayDir = java.nio.file.Paths.get(dataDir).isAbsolute() ? dataDir : "./" + dataDir;
        System.out.println("Storage Mode: " + bank.getPersistenceMode()
                + (bank.getPersistenceMode() == PersistenceMode.FILE ? " (" + displayDir + "/*.csv)" : " (SQL Database)"));

        while (true) {
            System.out.println("\n--- Main Menu ---");
            System.out.println("1. Register as Customer");
            System.out.println("2. Customer Login");
            System.out.println("3. Admin Login");
            System.out.println("0. Exit Application");
            String choice = read("Choose an option: ");

            switch (choice) {
                case "1" -> register();
                case "2" -> login(true);
                case "3" -> login(false);
                case "0" -> {
                    System.out.println("\nThank you for using the Banking & Fraud Detection System. Goodbye!");
                    return;
                }
                default -> System.out.println("Invalid option. Please choose 1, 2, 3, or 0.");
            }
        }
    }

    private static PersistenceMode resolveMode(String[] args) {
        if (hasFlag(args, "--jdbc")) {
            return PersistenceMode.JDBC;
        }
        String envMode = System.getenv("BANK_STORAGE");
        if ("jdbc".equalsIgnoreCase(envMode)) {
            return PersistenceMode.JDBC;
        }
        return PersistenceMode.FILE;
    }

    private static String resolveDataDir(String[] args) {
        for (String arg : args) {
            if (arg != null && arg.startsWith("--data=")) {
                String dir = arg.substring("--data=".length()).trim();
                if (!dir.isEmpty()) return dir;
            }
        }
        return "data";
    }

    private static boolean hasFlag(String[] args, String flag) {
        for (String arg : args) {
            if (flag.equalsIgnoreCase(arg)) return true;
        }
        return false;
    }

    // ---------- Authentication ----------

    private static void register() {
        try {
            System.out.println("\n--- Customer Registration ---");
            String name = read("Full Name: ");
            String username = read("Username (min 3 chars, no spaces): ");
            String password = read("Password (min 4 characters): ");
            Customer customer = bank.registerCustomer(name, username, password);
            System.out.println("✅ Registration successful! Your Customer ID is: " + customer.getCustomerId());
        } catch (BankException e) {
            System.out.println("❌ Registration Failed: " + e.getMessage());
        }
    }

    private static void login(boolean isCustomerExpected) {
        try {
            System.out.println("\n--- " + (isCustomerExpected ? "Customer" : "Admin") + " Login ---");
            String username = read("Username: ");
            String password = read("Password: ");
            User user = bank.login(username, password);

            if (isCustomerExpected && user instanceof Customer customer) {
                System.out.println("✅ Welcome, " + customer.getName() + " (" + customer.getCustomerId() + ")!");
                customerMenu(customer);
            } else if (!isCustomerExpected && user instanceof Admin admin) {
                System.out.println("✅ Welcome, Administrator " + admin.getName() + "!");
                adminMenu();
            } else {
                System.out.println("❌ Access Denied: This account is a " + user.getRole() + ". Please select the correct login option.");
            }
        } catch (BankException e) {
            System.out.println("❌ Login Error: " + e.getMessage());
        }
    }

    // ---------- Customer Portal ----------

    private static void customerMenu(Customer customer) {
        while (true) {
            System.out.println("\n=================================");
            System.out.println("       CUSTOMER DASHBOARD        ");
            System.out.println("=================================");
            System.out.println("1. Open Savings Account");
            System.out.println("2. Open Checking Account");
            System.out.println("3. Balance Enquiry & View Accounts");
            System.out.println("4. Deposit Money");
            System.out.println("5. Withdraw Money");
            System.out.println("6. Transfer Funds");
            System.out.println("7. View Transaction History");
            System.out.println("8. Filter Transaction History by Type");
            System.out.println("9. Close Account (Zero Balance)");
            System.out.println("0. Logout");
            String choice = read("Select option: ");

            try {
                switch (choice) {
                    case "1" -> {
                        System.out.println("\nOpening Savings Account (Requires min balance $500, earns 3.5% interest)");
                        double initial = readAmount("Initial Deposit ($0 for none): ");
                        Account acc = bank.openSavingsAccount(customer, initial);
                        System.out.println("✅ Savings Account created successfully: " + acc.getAccountNumber());
                    }
                    case "2" -> {
                        System.out.println("\nOpening Checking Account (Includes $1,000 overdraft protection)");
                        double initial = readAmount("Initial Deposit ($0 for none): ");
                        Account acc = bank.openCheckingAccount(customer, initial);
                        System.out.println("✅ Checking Account created successfully: " + acc.getAccountNumber());
                    }
                    case "3" -> showCustomerAccounts(customer);
                    case "4" -> {
                        String accNo = read("Account Number: ");
                        double amt = readAmount("Deposit Amount: $");
                        bank.deposit(customer, accNo, amt);
                        System.out.println("✅ Deposit successful.");
                    }
                    case "5" -> {
                        String accNo = read("Account Number: ");
                        double amt = readAmount("Withdrawal Amount: $");
                        bank.withdraw(customer, accNo, amt);
                        System.out.println("✅ Withdrawal successful.");
                    }
                    case "6" -> {
                        String from = read("From Account Number: ");
                        String to = read("To Account Number: ");
                        double amt = readAmount("Transfer Amount: $");
                        bank.transfer(customer, from, to, amt);
                        System.out.println("✅ Transfer completed successfully.");
                    }
                    case "7" -> showHistory(customer, null);
                    case "8" -> {
                        TransactionType filter = readTransactionType();
                        showHistory(customer, filter);
                    }
                    case "9" -> {
                        String accNo = read("Account Number to Close: ");
                        bank.closeAccount(customer, accNo);
                        System.out.println("✅ Account " + accNo + " has been CLOSED.");
                    }
                    case "0" -> {
                        System.out.println("Logged out successfully.");
                        return;
                    }
                    default -> System.out.println("Invalid option. Try again.");
                }
            } catch (BankException e) {
                System.out.println("❌ Operation Error: " + e.getMessage());
            }
        }
    }

    private static void showCustomerAccounts(Customer customer) {
        ArrayList<Account> accounts = bank.getCustomerAccounts(customer);
        if (accounts.isEmpty()) {
            System.out.println("ℹ️ You have no accounts open yet.");
            return;
        }
        System.out.println("\nYour Registered Accounts:");
        for (Account a : accounts) {
            System.out.println("  " + a);
        }
        System.out.printf("Total Active Portfolio Balance: $%.2f%n", bank.getTotalCustomerBalance(customer));
    }

    private static void showHistory(Customer customer, TransactionType typeFilter) throws BankException {
        String accNo = read("Enter Account Number: ");
        ArrayList<Transaction> history = typeFilter == null
                ? bank.getHistory(customer, accNo)
                : bank.getFilteredHistory(customer, accNo, typeFilter);
        if (history.isEmpty()) {
            System.out.println("ℹ️ No matching transactions recorded for account " + accNo);
            return;
        }
        System.out.println("\n--- Transaction History for " + accNo
                + (typeFilter != null ? " [" + typeFilter + "]" : "") + " ---");
        for (Transaction t : history) {
            System.out.println(t);
        }
    }

    private static TransactionType readTransactionType() {
        while (true) {
            System.out.println("Filter by type: 1) DEPOSIT  2) WITHDRAWAL  3) TRANSFER_OUT  4) TRANSFER_IN  5) INTEREST");
            String sel = read("Choose type (1-5): ");
            switch (sel) {
                case "1" -> { return TransactionType.DEPOSIT; }
                case "2" -> { return TransactionType.WITHDRAWAL; }
                case "3" -> { return TransactionType.TRANSFER_OUT; }
                case "4" -> { return TransactionType.TRANSFER_IN; }
                case "5" -> { return TransactionType.INTEREST; }
                default -> System.out.println("Invalid type selection.");
            }
        }
    }

    // ---------- Admin Portal ----------

    private static void adminMenu() {
        while (true) {
            System.out.println("\n=================================");
            System.out.println("    ADMIN SECURITY DASHBOARD     ");
            System.out.println("=================================");
            System.out.println("1. View All Fraud Alerts");
            System.out.println("2. View Pending Alerts Only");
            System.out.println("3. Resolve Fraud Alert");
            System.out.println("4. Dismiss Fraud Alert");
            System.out.println("5. Freeze Customer Account");
            System.out.println("6. Unfreeze Customer Account");
            System.out.println("7. View All Bank Accounts");
            System.out.println("8. Fraud Risk Analytics Summary");
            System.out.println("9. Credit Annual Savings Interest");
            System.out.println("0. Logout");
            String choice = read("Select option: ");

            try {
                switch (choice) {
                    case "1" -> printAlerts(bank.getAlerts(), "--- All Fraud Alerts ---", "ℹ️ No fraud alerts logged in the system.");
                    case "2" -> printAlerts(bank.getPendingAlerts(), "--- Pending Fraud Alerts ---", "✅ All fraud alerts are currently resolved or dismissed.");
                    case "3" -> {
                        int id = readPositiveInt("Enter Alert ID to Resolve: ");
                        bank.resolveAlert(id);
                        System.out.println("✅ Alert #" + id + " marked as RESOLVED.");
                    }
                    case "4" -> {
                        int id = readPositiveInt("Enter Alert ID to Dismiss: ");
                        bank.dismissAlert(id);
                        System.out.println("✅ Alert #" + id + " marked as DISMISSED.");
                    }
                    case "5" -> {
                        String acc = read("Enter Account Number to Freeze: ");
                        String reason = read("Reason for Freeze: ");
                        bank.freezeAccount(acc, reason);
                        System.out.println("🔒 Account " + acc + " has been FROZEN.");
                    }
                    case "6" -> {
                        String acc = read("Enter Account Number to Unfreeze: ");
                        bank.unfreezeAccount(acc);
                        System.out.println("🔓 Account " + acc + " is now ACTIVE.");
                    }
                    case "7" -> {
                        ArrayList<Account> all = bank.getAllAccounts();
                        if (all.isEmpty()) {
                            System.out.println("ℹ️ No accounts exist in the bank.");
                        } else {
                            System.out.println("\n--- Bank Accounts Master Ledger ---");
                            for (Account a : all) {
                                System.out.println("  " + a);
                            }
                        }
                    }
                    case "8" -> showRiskSummary();
                    case "9" -> {
                        int count = bank.applySavingsInterest();
                        System.out.println("✅ Credited annual interest to " + count + " active Savings account(s).");
                    }
                    case "0" -> {
                        System.out.println("Admin logged out.");
                        return;
                    }
                    default -> System.out.println("Invalid option. Try again.");
                }
            } catch (BankException e) {
                System.out.println("❌ Admin Action Error: " + e.getMessage());
            }
        }
    }

    private static void printAlerts(ArrayList<FraudAlert> alerts, String header, String emptyMsg) {
        if (alerts.isEmpty()) {
            System.out.println(emptyMsg);
            return;
        }
        System.out.println("\n" + header);
        for (FraudAlert fa : alerts) {
            System.out.println(fa);
        }
    }

    private static void showRiskSummary() {
        Map<RiskLevel, Long> summary = bank.getAlertRiskSummary();
        int total = bank.getAlerts().size();
        int pending = bank.getPendingAlerts().size();
        System.out.println("\n--- Fraud Risk Analytics Summary ---");
        System.out.println("Total Alerts: " + total + " | Pending: " + pending);
        for (Map.Entry<RiskLevel, Long> entry : summary.entrySet()) {
            System.out.printf("  %-10s : %d%n", entry.getKey(), entry.getValue());
        }
    }

    // ---------- Helper Input Methods ----------

    private static String read(String prompt) {
        System.out.print(prompt);
        if (!scanner.hasNextLine()) {
            System.out.println("\nInput stream closed. Exiting.");
            System.exit(0);
        }
        return scanner.nextLine().trim();
    }

    private static double readAmount(String prompt) {
        while (true) {
            try {
                double val = Double.parseDouble(read(prompt));
                if (Double.isFinite(val)) {
                    return val;
                }
                System.out.println("Amount must be a finite number.");
            } catch (NumberFormatException e) {
                System.out.println("Invalid number. Please re-enter.");
            }
        }
    }

    private static int readPositiveInt(String prompt) {
        while (true) {
            try {
                int val = Integer.parseInt(read(prompt));
                if (val > 0) {
                    return val;
                }
                System.out.println("Please enter a positive whole number.");
            } catch (NumberFormatException e) {
                System.out.println("Invalid integer. Please re-enter.");
            }
        }
    }
}
