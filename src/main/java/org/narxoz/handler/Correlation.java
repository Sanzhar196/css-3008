package org.narxoz.handler;

import org.slf4j.MDC;

final class Correlation {
    private Correlation() {
    }

    static String current() {
        String id = MDC.get("correlationId");
        return id == null || id.isBlank() ? "missing" : id;
    }
}
