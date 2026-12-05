package org.narxoz.handler;

import org.narxoz.config.AccountUsers;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class MeController {
    private final AccountUsers users;

    public MeController(AccountUsers users) {
        this.users = users;
    }

    @GetMapping("/api/me")
    @Operation(summary = "Show the authenticated profile and authorities")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Current authenticated user"),
            @ApiResponse(responseCode = "401", description = "Valid token required")
    })
    public MeResponse me(Authentication authentication) {
        return new MeResponse(authentication.getName(), users.profile(authentication.getName()), authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toList());
    }

    public record MeResponse(String username, AccountUsers.Profile profile, List<String> authorities) { }
}
