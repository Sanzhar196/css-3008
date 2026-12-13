package org.narxoz.handler;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Security exceptions thrown inside a controller or a service. Runs before ApiErrors. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AuthErrors {

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> badLogin() {
        return ResponseEntity.status(401)
                .body(new ApiError("UNAUTHENTICATED", "invalid credentials", Correlation.current()));
    }

    @ExceptionHandler(LoginRateLimiter.Limited.class)
    ResponseEntity<ApiError> limited(LoginRateLimiter.Limited failure) {
        return ResponseEntity.status(429)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(failure.retryAfter()))
                .body(new ApiError("RATE_LIMITED", "too many login attempts", Correlation.current()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> forbidden() {
        return ResponseEntity.status(403)
                .body(new ApiError("FORBIDDEN", "not allowed for your role", Correlation.current()));
    }
}
