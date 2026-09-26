package com.example.campaign.rules;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TimezoneResolver {

    // Longest prefixes first, so "+60" doesn't get shadowed by a shorter code.
    private static final Map<String, String> BY_COUNTRY_CODE = new LinkedHashMap<>();

    static {
        BY_COUNTRY_CODE.put("+852", "Asia/Hong_Kong");
        BY_COUNTRY_CODE.put("+60", "Asia/Kuala_Lumpur");
        BY_COUNTRY_CODE.put("+65", "Asia/Singapore");
        BY_COUNTRY_CODE.put("+62", "Asia/Jakarta");
        BY_COUNTRY_CODE.put("+66", "Asia/Bangkok");
        BY_COUNTRY_CODE.put("+63", "Asia/Manila");
        BY_COUNTRY_CODE.put("+84", "Asia/Ho_Chi_Minh");
        BY_COUNTRY_CODE.put("+81", "Asia/Tokyo");
        BY_COUNTRY_CODE.put("+82", "Asia/Seoul");
        BY_COUNTRY_CODE.put("+86", "Asia/Shanghai");
        BY_COUNTRY_CODE.put("+91", "Asia/Kolkata");
        BY_COUNTRY_CODE.put("+61", "Australia/Sydney");
        BY_COUNTRY_CODE.put("+44", "Europe/London");
        BY_COUNTRY_CODE.put("+49", "Europe/Berlin");
        BY_COUNTRY_CODE.put("+1", "America/New_York");
    }

    private TimezoneResolver() {
    }

    public static ZoneId resolve(String explicitTimezone, String phone, ZoneId fallback) {
        if (explicitTimezone != null && !explicitTimezone.isBlank()) {
            try {
                return ZoneId.of(explicitTimezone);
            } catch (DateTimeException ignored) {
                // bad value stored: fall through to the phone guess
            }
        }
        if (phone != null && phone.startsWith("+")) {
            for (Map.Entry<String, String> e : BY_COUNTRY_CODE.entrySet()) {
                if (phone.startsWith(e.getKey())) {
                    return ZoneId.of(e.getValue());
                }
            }
        }
        return fallback;
    }
}
