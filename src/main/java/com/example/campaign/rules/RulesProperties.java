package com.example.campaign.rules;

import java.time.LocalTime;
import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rules")
public record RulesProperties(LocalTime dndStart, LocalTime dndEnd, ZoneId defaultTimezone,
                              int dedupWindowMinutes) {

    public RulesProperties {
        if (dndStart == null) {
            dndStart = LocalTime.of(22, 0);
        }
        if (dndEnd == null) {
            dndEnd = LocalTime.of(8, 0);
        }
        if (defaultTimezone == null) {
            defaultTimezone = ZoneId.of("Asia/Kuala_Lumpur");
        }
        if (dedupWindowMinutes <= 0) {
            dedupWindowMinutes = 5;
        }
    }
}
