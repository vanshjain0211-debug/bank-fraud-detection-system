package com.service;

import com.exception.AuthenticationException;
import com.exception.BankException;
import com.model.Customer;
import com.model.User;
import com.repository.UserRepository;
import com.util.IdGenerator;
import com.util.ValidationUtil;

public class AuthenticationService {
    private final UserRepository userRepository;
    private int nextCustomerId = 1;

    public AuthenticationService(UserRepository userRepository) {
        this.userRepository = userRepository;
        initSequence();
    }

    private void initSequence() {
        for (User u : userRepository.findAll()) {
            if (u instanceof Customer c) {
                try {
                    String idStr = c.getCustomerId().replace("CUS", "");
                    int id = Integer.parseInt(idStr);
                    if (id >= nextCustomerId) nextCustomerId = id + 1;
                } catch (NumberFormatException ignored) {
                    // Ignore non-standard IDs
                }
            }
        }
    }

    public User authenticate(String username, String password) throws BankException {
        if (username == null || username.trim().isEmpty() || password == null) {
            throw new AuthenticationException("Username and password are required.");
        }
        User user = userRepository.findByUsername(username.trim());
        if (user == null || !user.checkPassword(password)) {
            throw new AuthenticationException("Invalid username or password.");
        }
        return user;
    }

    public Customer registerCustomer(String name, String username, String password) throws BankException {
        return registerCustomer(name, username, password, 0.0, 0.0);
    }

    public Customer registerCustomer(String name, String username, String password,
                                     double declaredMonthlyIncome, double expectedMonthlyTurnover) throws BankException {
        ValidationUtil.validateName(name);
        ValidationUtil.validateCredentials(username, password);
        ValidationUtil.validateNonNegativeAmount(declaredMonthlyIncome, "Declared monthly income");
        ValidationUtil.validateNonNegativeAmount(expectedMonthlyTurnover, "Expected monthly turnover");

        String normalizedUsername = username.trim();
        if (userRepository.findByUsername(normalizedUsername) != null) {
            throw new BankException("Username '" + normalizedUsername + "' is already registered.");
        }

        Customer customer = new Customer(IdGenerator.formatCustomerId(nextCustomerId++),
                name.trim(), normalizedUsername, password, declaredMonthlyIncome, expectedMonthlyTurnover);
        userRepository.save(customer);
        return customer;
    }

    public void updateCustomerFinancialProfile(Customer customer, double declaredMonthlyIncome,
                                               double expectedMonthlyTurnover) throws BankException {
        if (customer == null) {
            throw new AuthenticationException("Authenticated customer is required.");
        }
        ValidationUtil.validateNonNegativeAmount(declaredMonthlyIncome, "Declared monthly income");
        ValidationUtil.validateNonNegativeAmount(expectedMonthlyTurnover, "Expected monthly turnover");
        customer.setDeclaredMonthlyIncome(declaredMonthlyIncome);
        customer.setExpectedMonthlyTurnover(expectedMonthlyTurnover);
        userRepository.save(customer);
    }
}
