package com.repository;

import com.exception.BankException;
import com.model.Account;
import com.model.AccountStatus;
import com.model.CheckingAccount;
import com.model.SavingsAccount;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

public class JdbcAccountRepository implements AccountRepository {

    private Account mapRow(ResultSet rs) throws SQLException {
        String accNo = rs.getString("account_number");
        String owner = rs.getString("owner_username");
        double balance = rs.getDouble("balance");
        AccountStatus status = AccountStatus.valueOf(rs.getString("status"));
        LocalDateTime createdAt = LocalDateTime.parse(rs.getString("created_at"));
        if ("SAVINGS".equalsIgnoreCase(rs.getString("account_type"))) {
            return new SavingsAccount(accNo, owner, balance, status, createdAt,
                    rs.getDouble("minimum_balance"), rs.getDouble("interest_rate"));
        }
        return new CheckingAccount(accNo, owner, balance, status, createdAt, rs.getDouble("overdraft_limit"));
    }

    @Override
    public synchronized void save(Account account) throws BankException {
        double minBal = (account instanceof SavingsAccount sa) ? sa.getMinimumBalance() : 0.0;
        double rate = (account instanceof SavingsAccount sa) ? sa.getInterestRate() : 0.0;
        double overdraft = (account instanceof CheckingAccount ca) ? ca.getOverdraftLimit() : 0.0;

        if (findByAccountNumber(account.getAccountNumber()) == null) {
            DatabaseConnection.execute(
                    "INSERT INTO accounts (account_number, owner_username, balance, status, created_at, account_type, minimum_balance, interest_rate, overdraft_limit) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    account.getAccountNumber(), account.getOwnerUsername(), account.getBalance(),
                    account.getStatus().name(), account.getCreatedAt().toString(), account.getAccountType(),
                    minBal, rate, overdraft);
        } else {
            DatabaseConnection.execute(
                    "UPDATE accounts SET owner_username = ?, balance = ?, status = ?, created_at = ?, account_type = ?, minimum_balance = ?, interest_rate = ?, overdraft_limit = ? WHERE LOWER(account_number) = LOWER(?)",
                    account.getOwnerUsername(), account.getBalance(), account.getStatus().name(),
                    account.getCreatedAt().toString(), account.getAccountType(), minBal, rate, overdraft,
                    account.getAccountNumber());
        }
    }

    @Override
    public Account findByAccountNumber(String accountNumber) {
        if (accountNumber == null) return null;
        return DatabaseConnection.queryOne("SELECT * FROM accounts WHERE LOWER(account_number) = LOWER(?)", this::mapRow, accountNumber);
    }

    @Override
    public List<Account> findByOwner(String username) {
        if (username == null) return List.of();
        return DatabaseConnection.query("SELECT * FROM accounts WHERE LOWER(owner_username) = LOWER(?) ORDER BY account_number", this::mapRow, username);
    }

    @Override
    public List<Account> findAll() {
        return DatabaseConnection.query("SELECT * FROM accounts ORDER BY account_number", this::mapRow);
    }
}
