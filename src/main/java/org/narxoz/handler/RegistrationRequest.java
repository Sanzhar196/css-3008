package org.narxoz.handler;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.narxoz.config.AccountCredentials;
import org.springframework.lang.NonNull;

public record RegistrationRequest(
        @NotBlank @Size(max = 80) String firstName,
        @NotBlank @Size(max = 80) String lastName,
        @NotBlank @Email @Size(max = AccountCredentials.EMAIL_MAX)
        @Pattern(regexp = AccountCredentials.EMAIL_PATTERN) String email,
        @NotBlank @Pattern(regexp = "[+]7[67][0-9]{9}", message = "must be a Kazakhstan number") String phone,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) @NotBlank @Size(max = 72) String password,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) @NotBlank @Size(max = 72) String confirmPassword) {

    public RegistrationRequest {
        firstName = firstName == null ? null : firstName.strip();
        lastName = lastName == null ? null : lastName.strip();
        email = AccountCredentials.normalizeEmail(email);
        phone = AccountCredentials.normalizePhone(phone);
    }

    public String passwordProblem() {
        String problem = AccountCredentials.passwordProblem(password);
        if (problem != null) {
            return problem;
        }
        return password.equals(confirmPassword) ? null : "password confirmation does not match";
    }

    @Override
    @NonNull
    public String toString() {
        return "RegistrationRequest[redacted]";
    }
}
