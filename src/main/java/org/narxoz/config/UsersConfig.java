package org.narxoz.config;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class UsersConfig {
    @Bean
    ApplicationRunner initialAdmin(AccountUsers users, Environment environment, Validator validator) {
        return args -> {
            String email = AccountCredentials.normalizeEmail(environment.getProperty("POSTTRACK_ADMIN_EMAIL", ""));
            if (email.isEmpty()) {
                return;
            }
            String password = environment.getProperty("POSTTRACK_ADMIN_PASSWORD", "");
            if (!validator.validate(new AdminEmail(email)).isEmpty()
                    || AccountCredentials.passwordProblem(password) != null) {
                throw new IllegalStateException("Set a valid POSTTRACK_ADMIN_EMAIL and a strong POSTTRACK_ADMIN_PASSWORD");
            }
            users.bootstrapAdmin(email, password);
        };
    }

    private record AdminEmail(@NotBlank @Email @Pattern(regexp = AccountCredentials.EMAIL_PATTERN)
                              @Size(max = AccountCredentials.EMAIL_MAX) String email) {}
}
