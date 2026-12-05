package org.narxoz.config;

import jakarta.validation.Validator;
import org.narxoz.handler.RegistrationRequest;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class UsersConfig {
    @Bean
    ApplicationRunner initialAdmin(AccountUsers users, Environment environment, Validator validator) {
        return args -> {
            String username = environment.getProperty("POSTTRACK_ADMIN_USERNAME", "");
            String password = environment.getProperty("POSTTRACK_ADMIN_PASSWORD", "");
            if (username.isEmpty() && password.isEmpty()) {
                return;
            }
            var credentials = new RegistrationRequest(username, password);
            if (!validator.validate(credentials).isEmpty() || credentials.passwordProblem() != null
                    || password.codePointCount(0, password.length()) < 16) {
                throw new IllegalStateException("Set a valid POSTTRACK_ADMIN_USERNAME and a password of at least 16 characters without exceeding 72 UTF-8 bytes");
            }
            users.bootstrapAdmin(username, password);
        };
    }
}
