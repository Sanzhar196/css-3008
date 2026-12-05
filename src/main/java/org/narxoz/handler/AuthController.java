package org.narxoz.handler;

import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.narxoz.config.TokenService;
import org.narxoz.config.AccountUsers.AccountPrincipal;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthenticationManager authentication;
    private final TokenService tokens;

    public AuthController(AuthenticationManager authentication, TokenService tokens) {
        this.authentication = authentication;
        this.tokens = tokens;
    }

    @PostMapping("/login")
    @Operation(summary = "Issue a 15-minute access token")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bearer token issued"),
            @ApiResponse(responseCode = "400", description = "Username or password is blank"),
            @ApiResponse(responseCode = "401", description = "Bad username or password")
    })
    public LoginResponse login(@Valid @RequestBody LoginRequest body) {
        if (body.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadCredentialsException("bad username or password");
        }
        Authentication checked = authentication.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(body.username(), body.password()));
        List<String> roles = checked.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        var account = (AccountPrincipal) checked.getPrincipal();
        TokenService.IssuedToken issued = tokens.issue(checked.getName(), roles, account.tokenVersion());
        return new LoginResponse(issued.value(), "Bearer", issued.expiresInSeconds());
    }
}
