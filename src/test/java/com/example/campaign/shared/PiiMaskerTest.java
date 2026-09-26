package com.example.campaign.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PiiMaskerTest {

    @Test
    void email_keepsFirstLetterAndDomain() {
        assertEquals("j***@example.com", PiiMasker.maskEmail("john.doe@example.com"));
    }

    @Test
    void phone_keepsCountryPrefixAndLast3() {
        assertEquals("+601*****789", PiiMasker.maskPhone("+60123456789"));
        assertEquals("012****789", PiiMasker.maskPhone("0123456789"));
    }

    @Test
    void shortOrBrokenValues_areFullyMasked() {
        assertEquals("***", PiiMasker.maskPhone("12345"));
        assertEquals("***", PiiMasker.maskEmail("@nodomain"));
    }

    @Test
    void maskAddress_detectsType() {
        assertEquals("a***@b.com", PiiMasker.maskAddress("alice@b.com"));
        assertEquals("+601*****789", PiiMasker.maskAddress("+60123456789"));
        assertNull(PiiMasker.maskAddress(null));
    }
}
