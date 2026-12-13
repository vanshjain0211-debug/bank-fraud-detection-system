package com.model;

public class Customer extends User {
    private final String customerId;

    public Customer(String customerId, String name, String username, String password) {
        super(name, username, password);
        this.customerId = customerId;
    }

    public String getCustomerId() {
        return customerId;
    }

    @Override
    public String getRole() {
        return "Customer";
    }
}
