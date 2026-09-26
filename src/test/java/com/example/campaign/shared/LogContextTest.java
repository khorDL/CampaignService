package com.example.campaign.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class LogContextTest {

    @Test
    void fieldsExistInsideTheBlock_andAreGoneAfter() {
        try (var ignored = LogContext.with("tenantId", "t1", "campaignId", "c1")) {
            assertEquals("t1", MDC.get("tenantId"));
            assertEquals("c1", MDC.get("campaignId"));
        }
        assertNull(MDC.get("tenantId")); // no leak to the next task on this thread
        assertNull(MDC.get("campaignId"));
    }

    @Test
    void fieldsAreRemoved_evenWhenTheBlockThrows() {
        assertThrows(IllegalStateException.class, () -> {
            try (var ignored = LogContext.with("tenantId", "t1")) {
                throw new IllegalStateException("boom");
            }
        });
        assertNull(MDC.get("tenantId"));
    }

    @Test
    void nullValues_areSkipped() {
        try (var ignored = LogContext.with("correlationId", null, "tenantId", "t1")) {
            assertNull(MDC.get("correlationId"));
            assertEquals("t1", MDC.get("tenantId"));
        }
    }

    @Test
    void oddNumberOfArguments_isRejected() {
        assertThrows(IllegalArgumentException.class, () -> LogContext.with("tenantId"));
    }
}
