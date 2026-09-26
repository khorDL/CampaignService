package com.example.campaign.delivery;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.delivery")
public record DeliveryProperties(int batchSize, int maxRetries, int leaseSeconds, int rateLimitPerMinute,
                                 int circuitOpenSeconds, String providerBaseUrl) {

    public DeliveryProperties {
        if (batchSize <= 0 || maxRetries <= 0 || leaseSeconds <= 0 || rateLimitPerMinute <= 0) {
            throw new IllegalArgumentException("app.delivery.* values must be > 0");
        }
        if (circuitOpenSeconds <= 0) {
            circuitOpenSeconds = 30;
        }
    }
}
