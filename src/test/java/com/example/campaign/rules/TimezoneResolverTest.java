package com.example.campaign.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class TimezoneResolverTest {

    private static final ZoneId FALLBACK = ZoneId.of("Asia/Kuala_Lumpur");

    @Test
    void explicitTimezone_wins() {
        assertEquals(ZoneId.of("Europe/Paris"), TimezoneResolver.resolve("Europe/Paris", "+60123456789", FALLBACK));
    }

    @Test
    void phoneCountryCode_isUsed() {
        assertEquals(ZoneId.of("Asia/Singapore"), TimezoneResolver.resolve(null, "+6581234567", FALLBACK));
        assertEquals(ZoneId.of("Europe/London"), TimezoneResolver.resolve(null, "+447911123456", FALLBACK));
        assertEquals(ZoneId.of("Asia/Hong_Kong"), TimezoneResolver.resolve(null, "+85291234567", FALLBACK));
    }

    @Test
    void unknownOrLocalNumber_usesFallback() {
        assertEquals(FALLBACK, TimezoneResolver.resolve(null, "0123456789", FALLBACK));   // no country code
        assertEquals(FALLBACK, TimezoneResolver.resolve(null, "+999123456", FALLBACK));   // unknown code
        assertEquals(FALLBACK, TimezoneResolver.resolve("Not/AZone", null, FALLBACK));    // bad stored value
    }
}
