package com;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.*;
import com.repository.PersistenceMode;
import com.service.Bank;
import com.util.AppLogger;

import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

public class Main {
    private static Scanner scanner = new Scanner(System.in);
    private static Bank bank;

    public static void main(String[] args) {
        scanner = new Scanner(System.in);
        PersistenceMode mode = hasFlag(args, "--jdbc") || "jdbc".equalsIgnoreCase(System.getenv("BANK_STORAGE"))
                ? PersistenceMode.JDBC : PersistenceMode.FILE;
        String dataDir = resolveDataDir(args);
        if (hasFlag(args, "--debug")) AppLogger.setDebugEnabled(true);

        try {
            bank = new Bank(mode, dataDir);
        } catch (RuntimeException e) {
            System.err.println("❌ Startup Error: " + e.getMessage());
            System.exit(1);
            return;
        }

        String displayDir = Paths.get(dataDir).isAbsolute() ? dataDir : "./" + dataDir;
        System.out.println("=================================================");
        System.out.println("   🏛️  BANKING & FRAUD DETECTION SYSTEM (v2.0)   ");
        System.out.println("=================================================");
        System.out.println("Default Admin Login: admin / admin123");
        System.out.println("Storage Mode: " + bank.getPersistenceMode()
                + (mode == PersistenceMode.FILE ? " (" + displayDir + "/*.csv)" : " (SQL Database)"));

        while (true) {
            System.out.println("\n--- Main Menu ---\n1. Register as Customer\n2. Customer Login\n3. Admin Login\n0. Exit Application");
            switch (read("Choose an option: ")) {
                case "1" -> register();
                case "2" -> login(true);
                case "3" -> login(false);
                case "0" -> { System.out.println("\nThank you for using the Banking & Fraud Detection System. Goodbye!"); return; }
                default -> System.out.println("Invalid option. Please choose 1, 2, 3, or 0.");
            }
        }
    }

    private static String resolveDataDir(String[] args) {
        for (String arg : args) {
            if (arg != null && arg.startsWith("--data=") && arg.length() > 7) return arg.substring(7).trim();
        }
        return "data";
    }

    private static boolean hasFlag(String[] args, String flag) {
        for (String arg : args) if (flag.equalsIgnoreCase(arg)) return true;
        return false;
    }

    private static void register() {
        try {
            System.out.println("\n--- Customer Registration ---");
            String name = read("Full Name: ");
            String username = read("Username (min 3 chars, no spaces): ");
            String password = read("Password (min 4 characters): ");
            double income = readOptionalAmount("Declared Monthly Income (optional, blank or 0 to skip): $", 0.0);
            double turnover = readOptionalAmount("Expected Monthly Turnover (optional, blank or 0 to skip): $", 0.0);
            Customer c = bank.registerCustomer(name, username, password, income, turnover);
            System.out.println("✅ Registration successful! Your Customer ID is: " + c.getCustomerId());
        } catch (BankException e) {
            System.out.println("❌ Registration Failed: " + e.getMessage());
        }
    }

    private static void login(boolean expectCustomer) {
        try {
            System.out.println("\n--- " + (expectCustomer ? "Customer" : "Admin") + " Login ---");
            User user = bank.login(read("Username: "), read("Password: "));
            if (expectCustomer && user instanceof Customer c) {
                System.out.println("✅ Welcome, " + c.getName() + " (" + c.getCustomerId() + ")!");
                customerMenu(c);
            } else if (!expectCustomer && user instanceof Admin a) {
                System.out.println("✅ Welcome, Administrator " + a.getName() + "!");
                adminMenu();
            } else {
                System.out.println("❌ Access Denied: This account is a " + user.getRole() + ".");
            }
        } catch (BankException e) {
            System.out.println("❌ Login Error: " + e.getMessage());
        }
    }

    private static void customerMenu(Customer customer) {
        while (true) {
            System.out.println("\n=== CUSTOMER DASHBOARD ===");
            System.out.println("1. Open Savings Account   2. Open Checking Account   3. View Accounts & Balance");
            System.out.println("4. Deposit Money          5. Withdraw Money          6. Transfer Funds");
            System.out.println("7. Transaction History    8. Filter History by Type  9. Close Account ($0 Balance)");
            System.out.println("10. Financial Profile     0. Logout");
            try {
                switch (read("Select option: ")) {
                    case "1" -> System.out.println("✅ Savings Account created: " + bank.openSavingsAccount(customer, readAmount("Initial Deposit ($0 for none): ")).getAccountNumber());
                    case "2" -> System.out.println("✅ Checking Account created: " + bank.openCheckingAccount(customer, readAmount("Initial Deposit ($0 for none): ")).getAccountNumber());
                    case "3" -> {
                        List<Account> list = bank.getCustomerAccounts(customer);
                        printList(list, "\nYour Registered Accounts:", "ℹ️ You have no accounts open yet.");
                        if (!list.isEmpty()) System.out.printf("Total Active Portfolio Balance: $%.2f%n", bank.getTotalCustomerBalance(customer));
                    }
                    case "4" -> { bank.deposit(customer, read("Account Number: "), readAmount("Deposit Amount: $")); System.out.println("✅ Deposit successful."); }
                    case "5" -> { bank.withdraw(customer, read("Account Number: "), readAmount("Withdrawal Amount: $")); System.out.println("✅ Withdrawal successful."); }
                    case "6" -> { bank.transfer(customer, read("From Account: "), read("To Account: "), readAmount("Transfer Amount: $")); System.out.println("✅ Transfer completed."); }
                    case "7" -> showHistory(customer, null);
                    case "8" -> showHistory(customer, readTransactionType());
                    case "9" -> { String acc = read("Account Number to Close: "); bank.closeAccount(customer, acc); System.out.println("✅ Account " + acc + " CLOSED."); }
                    case "10" -> manageFinancialProfile(customer);
                    case "0" -> { System.out.println("Logged out successfully."); return; }
                    default -> System.out.println("Invalid option. Try again.");
                }
            } catch (BankException e) {
                System.out.println("❌ Operation Error: " + e.getMessage());
            }
        }
    }

    private static void manageFinancialProfile(Customer customer) throws BankException {
        System.out.println("\n--- Financial Profile ---");
        System.out.printf("Declared Monthly Income  : $%.2f%s%n", customer.getDeclaredMonthlyIncome(),
                customer.getDeclaredMonthlyIncome() == 0 ? " (not declared)" : "");
        System.out.printf("Expected Monthly Turnover: $%.2f%s%n", customer.getExpectedMonthlyTurnover(),
                customer.getExpectedMonthlyTurnover() == 0 ? " (not declared)" : "");
        String choice = read("Update financial profile? (y/n): ");
        if ("y".equalsIgnoreCase(choice) || "yes".equalsIgnoreCase(choice)) {
            double income = readOptionalAmount("Declared Monthly Income ($0 to clear, blank to keep current): $",
                    customer.getDeclaredMonthlyIncome());
            double turnover = readOptionalAmount("Expected Monthly Turnover ($0 to clear, blank to keep current): $",
                    customer.getExpectedMonthlyTurnover());
            bank.updateCustomerProfile(customer, income, turnover);
            System.out.println("✅ Financial profile updated.");
        }
    }

    private static void showHistory(Customer customer, TransactionType filter) throws BankException {
        String accNo = read("Enter Account Number: ");
        List<Transaction> txns = (filter == null) ? bank.getHistory(customer, accNo) : bank.getFilteredHistory(customer, accNo, filter);
        printList(txns, "\n--- Transaction History for " + accNo + (filter != null ? " [" + filter + "]" : "") + " ---", "ℹ️ No matching transactions.");
    }

    private static TransactionType readTransactionType() {
        TransactionType[] types = TransactionType.values();
        while (true) {
            System.out.println("Types: 1) DEPOSIT  2) WITHDRAWAL  3) TRANSFER_OUT  4) TRANSFER_IN  5) INTEREST");
            try {
                int idx = Integer.parseInt(read("Choose type (1-5): "));
                if (idx >= 1 && idx <= types.length) return types[idx - 1];
            } catch (NumberFormatException ignored) {}
            System.out.println("Invalid type selection.");
        }
    }

    private static void adminMenu() {
        while (true) {
            System.out.println("\n=== ADMIN SECURITY DASHBOARD ===");
            System.out.println("1. View All Alerts        2. View Pending Alerts     3. Resolve Alert");
            System.out.println("4. Dismiss Alert          5. Freeze Account          6. Unfreeze Account");
            System.out.println("7. View All Accounts      8. Fraud Risk Analytics    9. Credit Savings Interest");
            System.out.println("0. Logout");
            try {
                switch (read("Select option: ")) {
                    case "1" -> printList(criticalOnly(bank.getAlerts()), "\n--- All Fraud Alerts (CRITICAL) ---", "ℹ️ No CRITICAL fraud alerts logged.");
                    case "2" -> printList(criticalOnly(bank.getPendingAlerts()), "\n--- Pending Fraud Alerts (CRITICAL) ---", "✅ No pending CRITICAL alerts.");
                    case "3" -> { int id = readPositiveInt("Alert ID to Resolve: "); bank.resolveAlert(id); System.out.println("✅ Alert #" + id + " RESOLVED."); }
                    case "4" -> { int id = readPositiveInt("Alert ID to Dismiss: "); bank.dismissAlert(id); System.out.println("✅ Alert #" + id + " DISMISSED."); }
                    case "5" -> { String acc = read("Account Number to Freeze: "); bank.freezeAccount(acc, read("Reason: ")); System.out.println("🔒 Account " + acc + " FROZEN."); }
                    case "6" -> { String acc = read("Account Number to Unfreeze: "); bank.unfreezeAccount(acc); System.out.println("🔓 Account " + acc + " ACTIVE."); }
                    case "7" -> printList(bank.getAllAccounts(), "\n--- Bank Accounts Master Ledger ---", "ℹ️ No accounts exist.");
                    case "8" -> showRiskSummary();
                    case "9" -> System.out.println("✅ Credited annual interest to " + bank.applySavingsInterest() + " active Savings account(s).");
                    case "0" -> { System.out.println("Admin logged out."); return; }
                    default -> System.out.println("Invalid option. Try again.");
                }
            } catch (BankException e) {
                System.out.println("❌ Admin Action Error: " + e.getMessage());
            }
        }
    }

    private static List<FraudAlert> criticalOnly(List<FraudAlert> alerts) {
        return alerts.stream().filter(a -> a.getRiskLevel() == RiskLevel.CRITICAL).toList();
    }

    private static void showRiskSummary() {
        Map<RiskLevel, Long> summary = bank.getAlertRiskSummary();
        System.out.println("\n--- Fraud Risk Analytics Summary ---");
        System.out.println("Total Alerts: " + bank.getAlerts().size() + " | Pending: " + bank.getPendingAlerts().size());
        summary.forEach((level, count) -> System.out.printf("  %-10s : %d%n", level, count));
    }

    private static void printList(List<?> items, String header, String emptyMsg) {
        if (items.isEmpty()) { System.out.println(emptyMsg); return; }
        System.out.println(header);
        items.forEach(item -> System.out.println("  " + item));
    }

    private static String read(String prompt) {
        System.out.print(prompt);
        if (!scanner.hasNextLine()) { System.out.println("\nInput stream closed. Exiting."); System.exit(0); }
        return scanner.nextLine().trim();
    }

    private static double readAmount(String prompt) {
        while (true) {
            try {
                double val = Double.parseDouble(read(prompt));
                if (Double.isFinite(val)) return val;
            } catch (NumberFormatException ignored) {}
            System.out.println("Invalid finite number. Please re-enter.");
        }
    }

    private static double readOptionalAmount(String prompt, double defaultValue) {
        while (true) {
            String raw = read(prompt);
            if (raw.isEmpty()) return defaultValue;
            try {
                double val = Double.parseDouble(raw);
                if (Double.isFinite(val) && val >= 0) return val;
            } catch (NumberFormatException ignored) {}
            System.out.println("Invalid finite non-negative number. Please re-enter.");
        }
    }

    private static int readPositiveInt(String prompt) {
        while (true) {
            try {
                int val = Integer.parseInt(read(prompt));
                if (val > 0) return val;
            } catch (NumberFormatException ignored) {}
            System.out.println("Please enter a positive whole number.");
        }
    }
}
