package com.service;

import com.exception.BankException;
import com.fraud.RiskLevel;
import com.model.FraudAlert;

import java.util.List;
import java.util.Map;

public interface FraudMonitoringService {
    List<FraudAlert> getAllAlerts();
    List<FraudAlert> getPendingAlerts();
    List<FraudAlert> getAlertsByRiskLevel(RiskLevel riskLevel);
    Map<RiskLevel, Long> getAlertRiskSummary();
    void resolveAlert(int alertId) throws BankException;
    void dismissAlert(int alertId) throws BankException;
    void freezeAccount(String accountNumber, String reason) throws BankException;
    void unfreezeAccount(String accountNumber) throws BankException;
}
