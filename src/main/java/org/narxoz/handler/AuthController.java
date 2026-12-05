package org.narxoz.handler;

import jakarta.servlet.http.HttpServletRequest;
import org.narxoz.config.AccountCredentials;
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

import java.util.List;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthenticationManager authentication;
    private final TokenService tokens;
    private final LoginRateLimiter limiter;

    public AuthController(AuthenticationManager authentication, TokenService tokens, LoginRateLimiter limiter) {
        this.authentication = authentication;
        this.tokens = tokens;
        this.limiter = limiter;
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in with email and issue a 15-minute access token")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bearer token issued"),
            @ApiResponse(responseCode = "401", description = "Invalid credentials"),
            @ApiResponse(responseCode = "429", description = "Too many login attempts")
    })
    public LoginResponse login(@RequestBody LoginRequest body, HttpServletRequest request) {
        return limiter.authenticate(request.getRemoteAddr(), () -> issue(body));
    }

    private LoginResponse issue(LoginRequest body) {
        String email = AccountCredentials.normalizeEmail(body.email());
        if (email == null || email.isBlank() || email.length() > AccountCredentials.EMAIL_MAX
                || !AccountCredentials.withinBcryptLimit(body.password()) || body.password().isEmpty()) {
            throw new BadCredentialsException("invalid credentials");
        }
        Authentication checked = authentication.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(email, body.password()));
        List<String> roles = checked.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        var account = (AccountPrincipal) checked.getPrincipal();
        TokenService.IssuedToken issued = tokens.issue(checked.getName(), roles, account.tokenVersion());
        return new LoginResponse(issued.value(), "Bearer", issued.expiresInSeconds());
    }
}
