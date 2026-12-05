package org.narxoz.handler;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.narxoz.config.AccountUsers;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

@RestController
public class RegistrationController {
    private final AccountUsers users;

    public RegistrationController(AccountUsers users) {
        this.users = users;
    }

    @PostMapping("/api/v1/auth/register")
    @Operation(summary = "Create a CLIENT account")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Account created",
                    content = @Content(schema = @Schema(implementation = AccountUsers.Account.class))),
            @ApiResponse(responseCode = "400", description = "Invalid account details or password",
                    content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Email unavailable",
                    content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    public ResponseEntity<?> register(@Valid @RequestBody RegistrationRequest body) {
        String problem = body.passwordProblem();
        if (problem != null) {
            return ResponseEntity.badRequest()
                    .body(new ApiError("VALIDATION", problem, Correlation.current()));
        }
        return created(users.register(profile(body), body.password()));
    }

    static AccountUsers.Profile profile(RegistrationRequest body) {
        return new AccountUsers.Profile(body.firstName(), body.lastName(), body.email(), body.phone());
    }

    static ResponseEntity<?> created(Optional<AccountUsers.Account> account) {
        return account.<ResponseEntity<?>>map(value -> ResponseEntity.status(HttpStatus.CREATED).body(value))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(new ApiError("DUPLICATE", "email is not available", Correlation.current())));
    }
}
