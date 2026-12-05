package com.servicehub.service;

import com.servicehub.model.dto.UserDTO;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String LOCK_FIRST_ADMIN = "SELECT pg_advisory_xact_lock(1936028278, 1)";

    private final UserService users;
    private final JdbcTemplate jdbc;
    private final Validator validator;
    private final String email;
    private final String password;
    private final String fullName;

    public AdminBootstrap(UserService users, JdbcTemplate jdbc, Validator validator,
            @Value("${ADMIN_EMAIL:}") String email, @Value("${ADMIN_PASSWORD:}") String password,
            @Value("${ADMIN_FULL_NAME:Administrador ServiceHub}") String fullName) {
        this.users = users;
        this.jdbc = jdbc;
        this.validator = validator;
        this.email = email;
        this.password = password;
        this.fullName = fullName.isBlank() ? "Administrador ServiceHub" : fullName;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        if (email.isBlank() && password.isBlank()) return;
        if (email.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Configure ADMIN_EMAIL e ADMIN_PASSWORD em conjunto.");
        }

        UserDTO account = new UserDTO();
        account.setEmail(email);
        account.setPassword(password);
        account.setFullName(fullName);
        var invalidFields = validator.validate(account).stream()
                .map(ConstraintViolation::getPropertyPath).map(Object::toString).distinct().sorted().toList();
        if (!invalidFields.isEmpty()) {
            throw new IllegalStateException("Configuração inválida do administrador inicial em " + invalidFields);
        }

        // Multiple instances may start on the same database before there is a user row to lock.
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            if ("PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) {
                try (var statement = connection.createStatement()) {
                    statement.execute(LOCK_FIRST_ADMIN);
                }
            }
            return null;
        });
        if (users.createFirstAdmin(account)) {
            LOG.info("Administrador inicial criado.");
        }
    }
}
