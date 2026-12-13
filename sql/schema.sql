-- Database schema for Banking & Fraud Detection System (JDBC Mode)
-- Compatible with MySQL 8+ and standard SQL databases.

CREATE TABLE IF NOT EXISTS users (
    username VARCHAR(64) PRIMARY KEY,
    password VARCHAR(255) NOT NULL,
    name VARCHAR(120) NOT NULL,
    role VARCHAR(32) NOT NULL,
    customer_id VARCHAR(32) NOT NULL DEFAULT '',
    declared_monthly_income DOUBLE NOT NULL DEFAULT 0.0,
    expected_monthly_turnover DOUBLE NOT NULL DEFAULT 0.0
);

CREATE TABLE IF NOT EXISTS accounts (
    account_number VARCHAR(32) PRIMARY KEY,
    owner_username VARCHAR(64) NOT NULL,
    balance DOUBLE NOT NULL DEFAULT 0.0,
    status VARCHAR(24) NOT NULL,
    created_at VARCHAR(64) NOT NULL,
    account_type VARCHAR(24) NOT NULL,
    minimum_balance DOUBLE NOT NULL DEFAULT 0.0,
    interest_rate DOUBLE NOT NULL DEFAULT 0.0,
    overdraft_limit DOUBLE NOT NULL DEFAULT 0.0,
    CONSTRAINT fk_accounts_owner FOREIGN KEY (owner_username) REFERENCES users(username)
);

CREATE TABLE IF NOT EXISTS transactions (
    id INT PRIMARY KEY,
    account_number VARCHAR(32) NOT NULL,
    type VARCHAR(24) NOT NULL,
    amount DOUBLE NOT NULL,
    balance_after DOUBLE NOT NULL,
    related_account VARCHAR(64) NOT NULL,
    timestamp VARCHAR(64) NOT NULL,
    CONSTRAINT fk_transactions_account FOREIGN KEY (account_number) REFERENCES accounts(account_number)
);

CREATE TABLE IF NOT EXISTS fraud_alerts (
    alert_id INT PRIMARY KEY,
    account_number VARCHAR(32) NOT NULL,
    transaction_id INT NOT NULL,
    amount DOUBLE NOT NULL,
    reason TEXT NOT NULL,
    risk_level VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    timestamp VARCHAR(64) NOT NULL,
    CONSTRAINT fk_alerts_account FOREIGN KEY (account_number) REFERENCES accounts(account_number),
    CONSTRAINT fk_alerts_txn FOREIGN KEY (transaction_id) REFERENCES transactions(id)
);
