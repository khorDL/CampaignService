package com.example.campaign.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ValueObjectTest {

    @Test
    void email_valid_isAccepted() {
        assertEquals("john@example.com", new EmailAddress("john@example.com").value());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not-an-email", "a@b", "@example.com", "john@"})
    void email_invalid_isRejected(String raw) {
        assertThrows(IllegalArgumentException.class, () -> new EmailAddress(raw));
    }

    @Test
    void email_errorMessage_doesNotLeakPii() {
        var ex = assertThrows(IllegalArgumentException.class, () -> new EmailAddress("secret-person@nowhere"));
        assertEquals("Invalid email address format", ex.getMessage());
    }

    @Test
    void phone_formatting_isStripped() {
        assertEquals("+60123456789", new PhoneNumber("+60 12-345 6789").value());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-------", "+++++++", "1+2+3+4", "12345", "1234567890123456", "abc1234567"})
    void phone_invalid_isRejected(String raw) {
        assertThrows(IllegalArgumentException.class, () -> new PhoneNumber(raw));
    }

    @Test
    void tenantId_null_isRejected() {
        assertThrows(IllegalArgumentException.class, () -> new TenantId(null));
    }

    @Test
    void tenantId_parsesString() {
        UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
        assertEquals(new TenantId(id), TenantId.of("11111111-1111-1111-1111-111111111111"));
    }
}
