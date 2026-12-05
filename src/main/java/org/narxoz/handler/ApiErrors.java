package org.narxoz.handler;

import org.narxoz.domain.DownstreamRejected;
import org.narxoz.domain.DownstreamUnavailable;
import org.narxoz.domain.DuplicateRequest;
import org.narxoz.domain.InvalidTransition;
import org.narxoz.domain.MissingRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrors {
    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex) {
        FieldError error = ex.getBindingResult().getFieldError();
        String message = error == null
                ? "request is not valid"
                : words(error.getField()) + " " + error.getDefaultMessage();
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION", message, Correlation.current()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> badId() {
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION", "id must be a UUID", Correlation.current()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> notJson() {
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION", "body must be JSON", Correlation.current()));
    }

    @ExceptionHandler(MissingRequest.class)
    ResponseEntity<ApiError> missing(MissingRequest ex) {
        return ResponseEntity.status(404)
                .body(new ApiError("NOT_FOUND", ex.getMessage(), Correlation.current()));
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    ResponseEntity<ApiError> noResource() {
        return ResponseEntity.status(404)
                .body(new ApiError("NOT_FOUND", "not found", Correlation.current()));
    }

    @ExceptionHandler(DuplicateRequest.class)
    ResponseEntity<ApiError> duplicate(DuplicateRequest ex) {
        return ResponseEntity.status(409)
                .body(new ApiError("DUPLICATE", ex.getMessage(), Correlation.current()));
    }

    @ExceptionHandler(InvalidTransition.class)
    ResponseEntity<ApiError> invalidTransition(InvalidTransition ex) {
        return ResponseEntity.status(409)
                .body(new ApiError("INVALID_TRANSITION", ex.getMessage(), Correlation.current()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> unsupported() {
        return ResponseEntity.status(415)
                .body(new ApiError("UNSUPPORTED", "unsupported content type", Correlation.current()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> resourceError(ResponseStatusException ex) {
        String code = switch (ex.getStatusCode().value()) {
            case 400 -> "VALIDATION";
            case 404 -> "NOT_FOUND";
            case 409 -> "DUPLICATE";
            default -> "REQUEST_FAILED";
        };
        return ResponseEntity.status(ex.getStatusCode())
                .body(new ApiError(code, ex.getReason(), Correlation.current()));
    }

    @ExceptionHandler(DownstreamUnavailable.class)
    ResponseEntity<ApiError> downstreamUnavailable() {
        log.info("downstream unavailable");
        return ResponseEntity.status(503)
                .body(new ApiError("DOWNSTREAM", "downstream unavailable", Correlation.current()));
    }

    @ExceptionHandler(DownstreamRejected.class)
    ResponseEntity<ApiError> downstreamRejected() {
        log.info("downstream rejected the request");
        return ResponseEntity.status(422)
                .body(new ApiError("DOWNSTREAM_REJECTED", "downstream rejected the request", Correlation.current()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception ex) {
        String id = Correlation.current();
        log.error("unexpected error, correlationId={}", id, ex);
        return ResponseEntity.status(500)
                .body(new ApiError("INTERNAL", "unexpected error", id));
    }

    /** businessKey becomes "business key", title stays "title". */
    private static String words(String field) {
        return field.replaceAll("([A-Z])", " $1").toLowerCase();
    }
}
