package org.narxoz.handler;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.narxoz.config.AccountUsers;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/operators")
@SecurityRequirement(name = "bearerAuth")
public class OperatorController {
    private final AccountUsers users;

    public OperatorController(AccountUsers users) {
        this.users = users;
    }

    @GetMapping
    public List<AccountUsers.Account> list() {
        return users.operators();
    }

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody RegistrationRequest body) {
        String problem = body.passwordProblem();
        if (problem != null) {
            return ResponseEntity.badRequest()
                    .body(new ApiError("VALIDATION", problem, Correlation.current()));
        }
        return RegistrationController.created(users.createOperator(RegistrationController.profile(body), body.password()));
    }

    @PatchMapping("/{username}")
    public ResponseEntity<?> setActive(@PathVariable String username, @Valid @RequestBody OperatorStatus body) {
        return users.setOperatorActive(username, body.active()).<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(new ApiError("NOT_FOUND", "operator not found", Correlation.current())));
    }

    public record OperatorStatus(@NotNull Boolean active) {}
}
