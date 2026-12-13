package com.model;

public class Customer extends User {
    private final String customerId;
    private double declaredMonthlyIncome;
    private double expectedMonthlyTurnover;

    public Customer(String customerId, String name, String username, String password) {
        this(customerId, name, username, password, 0.0, 0.0);
    }

    public Customer(String customerId, String name, String username, String password,
                    double declaredMonthlyIncome, double expectedMonthlyTurnover) {
        super(name, username, password);
        this.customerId = customerId;
        this.declaredMonthlyIncome = declaredMonthlyIncome;
        this.expectedMonthlyTurnover = expectedMonthlyTurnover;
    }

    public String getCustomerId() {
        return customerId;
    }

    public double getDeclaredMonthlyIncome() {
        return declaredMonthlyIncome;
    }

    public void setDeclaredMonthlyIncome(double declaredMonthlyIncome) {
        this.declaredMonthlyIncome = declaredMonthlyIncome;
    }

    public double getExpectedMonthlyTurnover() {
        return expectedMonthlyTurnover;
    }

    public void setExpectedMonthlyTurnover(double expectedMonthlyTurnover) {
        this.expectedMonthlyTurnover = expectedMonthlyTurnover;
    }

    @Override
    public String getRole() {
        return "Customer";
    }
}
