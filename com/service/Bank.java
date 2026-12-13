package com.service;

import com.exception.BankException;
import com.fraud.FraudDetectionEngine;
import com.fraud.RiskLevel;
import com.model.Account;
import com.model.Customer;
import com.model.FraudAlert;
import com.model.Transaction;
import com.model.TransactionType;
import com.model.User;
import com.repository.*;

import java.util.List;
import java.util.Map;

/**
 * Facade unifying authentication, banking operations, and fraud monitoring.
 */
public class Bank {
    private final PersistenceMode persistenceMode;
    private final AuthenticationService authService;
    private final BankingService bankingService;
    private final FraudMonitoringService fraudService;

    public Bank() { this(PersistenceMode.FILE, "data"); }
    public Bank(String dataDir) { this(PersistenceMode.FILE, dataDir); }

    public Bank(PersistenceMode mode, String dataDir) {
        this.persistenceMode = (mode == null) ? PersistenceMode.FILE : mode;
        UserRepository userRepo;
        AccountRepository accountRepo;
        TransactionRepository txnRepo;
        FraudAlertRepository alertRepo;

        if (this.persistenceMode == PersistenceMode.JDBC) {
            try {
                DatabaseConnection.initializeSchema();
            } catch (BankException e) {
                throw new IllegalStateException("Cannot start Bank in JDBC mode: " + e.getMessage(), e);
            }
            userRepo = new JdbcUserRepository();
            accountRepo = new JdbcAccountRepository();
            txnRepo = new JdbcTransactionRepository();
            alertRepo = new JdbcFraudAlertRepository();
        } else {
            String dir = (dataDir == null || dataDir.isBlank()) ? "data" : dataDir;
            userRepo = new FileUserRepository(dir + "/users.csv");
            accountRepo = new FileAccountRepository(dir + "/accounts.csv");
            txnRepo = new FileTransactionRepository(dir + "/transactions.csv");
            alertRepo = new FileFraudAlertRepository(dir + "/alerts.csv");
        }

        this.authService = new AuthenticationService(userRepo);
        FraudDetectionEngine engine = new FraudDetectionEngine(
                username -> userRepo.findByUsername(username) instanceof Customer c ? c : null);
        this.bankingService = new BankingServiceImpl(accountRepo, txnRepo, alertRepo, engine);
        this.fraudService = new FraudMonitoringServiceImpl(alertRepo, accountRepo);
    }

    public PersistenceMode getPersistenceMode() { return persistenceMode; }

    public User login(String username, String password) throws BankException { return authService.authenticate(username, password); }
    public Customer registerCustomer(String name, String username, String password) throws BankException { return authService.registerCustomer(name, username, password); }
    public Customer registerCustomer(String name, String username, String password, double declaredMonthlyIncome, double expectedMonthlyTurnover) throws BankException {
        return authService.registerCustomer(name, username, password, declaredMonthlyIncome, expectedMonthlyTurnover);
    }
    public void updateCustomerProfile(Customer c, double declaredMonthlyIncome, double expectedMonthlyTurnover) throws BankException {
        authService.updateCustomerFinancialProfile(c, declaredMonthlyIncome, expectedMonthlyTurnover);
    }

    public Account openSavingsAccount(Customer c, double initialDeposit) throws BankException { return bankingService.openSavingsAccount(c, initialDeposit); }
    public Account openCheckingAccount(Customer c, double initialDeposit) throws BankException { return bankingService.openCheckingAccount(c, initialDeposit); }
    public void deposit(Customer c, String accNo, double amt) throws BankException { bankingService.deposit(c, accNo, amt); }
    public void withdraw(Customer c, String accNo, double amt) throws BankException { bankingService.withdraw(c, accNo, amt); }
    public void transfer(Customer c, String from, String to, double amt) throws BankException { bankingService.transfer(c, from, to, amt); }
    public void closeAccount(Customer c, String accNo) throws BankException { bankingService.closeAccount(c, accNo); }
    public int applySavingsInterest() throws BankException { return bankingService.applyInterestToSavingsAccounts(); }

    public List<Account> getCustomerAccounts(Customer c) { return bankingService.getCustomerAccounts(c); }
    public double getTotalCustomerBalance(Customer c) { return bankingService.getTotalBalance(c); }
    public Account getOwnedAccount(Customer c, String accNo) throws BankException { return bankingService.getOwnedAccount(c, accNo); }
    public List<Transaction> getHistory(Customer c, String accNo) throws BankException { return bankingService.getAccountHistory(c, accNo); }
    public List<Transaction> getFilteredHistory(Customer c, String accNo, TransactionType type) throws BankException { return bankingService.getFilteredHistory(c, accNo, type); }
    public List<Account> getAllAccounts() { return bankingService.getAllAccounts(); }

    public List<FraudAlert> getAlerts() { return fraudService.getAllAlerts(); }
    public List<FraudAlert> getPendingAlerts() { return fraudService.getPendingAlerts(); }
    public List<FraudAlert> getAlertsByRiskLevel(RiskLevel level) { return fraudService.getAlertsByRiskLevel(level); }
    public Map<RiskLevel, Long> getAlertRiskSummary() { return fraudService.getAlertRiskSummary(); }
    public void resolveAlert(int alertId) throws BankException { fraudService.resolveAlert(alertId); }
    public void dismissAlert(int alertId) throws BankException { fraudService.dismissAlert(alertId); }
    public void freezeAccount(String accNo, String reason) throws BankException { fraudService.freezeAccount(accNo, reason); }
    public void unfreezeAccount(String accNo) throws BankException { fraudService.unfreezeAccount(accNo); }
}
