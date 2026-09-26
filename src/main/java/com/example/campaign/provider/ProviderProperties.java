package com.example.campaign.provider;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.provider")
public record ProviderProperties(int latencyMinMs, int latencyMaxMs,
                                 double failureRateMin, double failureRateMax,
                                 int rateLimitPerMinute) {

    public ProviderProperties {
        if (latencyMinMs < 0 || latencyMaxMs < latencyMinMs) {
            throw new IllegalArgumentException("need 0 <= latency-min-ms <= latency-max-ms");
        }
        if (failureRateMin < 0 || failureRateMax > 1 || failureRateMax < failureRateMin) {
            throw new IllegalArgumentException("need 0 <= failure-rate-min <= failure-rate-max <= 1");
        }
        if (rateLimitPerMinute <= 0) {
            throw new IllegalArgumentException("rate-limit-per-minute must be > 0");
        }
    }
}
