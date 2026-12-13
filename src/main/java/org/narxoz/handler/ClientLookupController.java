package org.narxoz.handler;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.narxoz.config.AccountUsers;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class ClientLookupController {
    private final AccountUsers users;

    public ClientLookupController(AccountUsers users) {
        this.users = users;
    }

    @GetMapping("/api/v1/clients/by-code/{code}")
    @Operation(summary = "Find an active client by exact customer code", description = "Requires OPERATOR.")
    public AccountUsers.ClientMatch find(@PathVariable String code) {
        String normalized = code.strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches(AccountUsers.CUSTOMER_CODE_PATTERN)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid customer code");
        }
        return users.findClientByCode(normalized)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "client not found"));
    }
}
