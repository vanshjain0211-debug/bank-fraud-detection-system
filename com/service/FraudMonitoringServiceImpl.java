package com.service;

import com.exception.BankException;
import com.exception.InvalidTransactionException;
import com.exception.ResourceNotFoundException;
import com.fraud.RiskLevel;
import com.model.Account;
import com.model.AccountStatus;
import com.model.AlertStatus;
import com.model.FraudAlert;
import com.repository.AccountRepository;
import com.repository.FraudAlertRepository;
import com.util.AppLogger;
import com.util.ValidationUtil;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class FraudMonitoringServiceImpl implements FraudMonitoringService {
    private final FraudAlertRepository alertRepo;
    private final AccountRepository accountRepo;

    public FraudMonitoringServiceImpl(FraudAlertRepository alertRepo, AccountRepository accountRepo) {
        this.alertRepo = alertRepo;
        this.accountRepo = accountRepo;
    }

    @Override public List<FraudAlert> getAllAlerts() { return alertRepo.findAll(); }

    @Override
    public List<FraudAlert> getPendingAlerts() {
        return alertRepo.findAll().stream().filter(a -> a.getStatus() == AlertStatus.PENDING).toList();
    }

    @Override
    public List<FraudAlert> getAlertsByRiskLevel(RiskLevel riskLevel) {
        return riskLevel == null ? getAllAlerts()
                : alertRepo.findAll().stream().filter(a -> a.getRiskLevel() == riskLevel).toList();
    }

    @Override
    public Map<RiskLevel, Long> getAlertRiskSummary() {
        Map<RiskLevel, Long> summary = new EnumMap<>(RiskLevel.class);
        for (RiskLevel level : RiskLevel.values()) summary.put(level, 0L);
        for (FraudAlert alert : alertRepo.findAll()) summary.merge(alert.getRiskLevel(), 1L, Long::sum);
        return summary;
    }

    @Override public void resolveAlert(int alertId) throws BankException { updateAlertStatus(alertId, AlertStatus.RESOLVED); }
    @Override public void dismissAlert(int alertId) throws BankException { updateAlertStatus(alertId, AlertStatus.DISMISSED); }

    private void updateAlertStatus(int alertId, AlertStatus status) throws BankException {
        if (alertId <= 0) throw new InvalidTransactionException("Alert ID must be a positive integer.");
        FraudAlert alert = alertRepo.findById(alertId);
        if (alert == null) throw new ResourceNotFoundException("Fraud Alert #" + alertId + " not found.");
        alert.setStatus(status);
        alertRepo.save(alert);
    }

    @Override
    public void freezeAccount(String accountNumber, String reason) throws BankException {
        ValidationUtil.validateNonBlank(reason, "Freeze reason");
        setAccountLock(accountNumber, AccountStatus.FROZEN);
        AppLogger.debug("Account " + accountNumber.trim() + " frozen. Reason: " + reason.trim());
    }

    @Override
    public void unfreezeAccount(String accountNumber) throws BankException {
        setAccountLock(accountNumber, AccountStatus.ACTIVE);
        AppLogger.debug("Account " + accountNumber.trim() + " unfrozen.");
    }

    private void setAccountLock(String accountNumber, AccountStatus status) throws BankException {
        ValidationUtil.validateNonBlank(accountNumber, "Account number");
        Account account = accountRepo.findByAccountNumber(accountNumber.trim());
        if (account == null) throw new ResourceNotFoundException("Account " + accountNumber + " not found.");
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new InvalidTransactionException("Account " + accountNumber + " is CLOSED and cannot change lock status.");
        }
        account.setStatus(status);
        accountRepo.save(account);
    }
}
