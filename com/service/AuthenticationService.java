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
        ValidationUtil.validateName(name);
        ValidationUtil.validateCredentials(username, password);

        String normalizedUsername = username.trim();
        if (userRepository.findByUsername(normalizedUsername) != null) {
            throw new BankException("Username '" + normalizedUsername + "' is already registered.");
        }

        Customer customer = new Customer(IdGenerator.formatCustomerId(nextCustomerId++), name.trim(), normalizedUsername, password);
        userRepository.save(customer);
        return customer;
    }
}
