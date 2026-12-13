package org.narxoz.handler;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.lang.NonNull;

public record LoginRequest(String email, @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password) {

    @Override
    @NonNull
    public String toString() {
        return "LoginRequest[redacted]";
    }
}
