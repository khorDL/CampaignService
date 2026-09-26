package com.example.campaign.delivery;

import com.example.campaign.shared.NewAwareEntity;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "delivery_attempt")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeliveryAttempt extends NewAwareEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "attempt_no", nullable = false, updatable = false)
    private int attemptNo;

    @Column(name = "provider_message_id", length = 255, updatable = false)
    private String providerMessageId;

    @Column(name = "provider_status", nullable = false, length = 32, updatable = false)
    private String providerStatus;

    @Column(name = "latency_ms", updatable = false)
    private Integer latencyMs;

    @Column(name = "error_message", length = 255, updatable = false)
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static DeliveryAttempt record(UUID jobId, UUID tenantId, int attemptNo,
                                         String providerStatus, String providerMessageId,
                                         Integer latencyMs, String errorMessage, Instant now) {
        if (jobId == null || tenantId == null) {
            throw new IllegalArgumentException("jobId and tenantId are required");
        }
        if (attemptNo < 1) {
            throw new IllegalArgumentException("attemptNo starts at 1");
        }
        if (providerStatus == null || providerStatus.isBlank()) {
            throw new IllegalArgumentException("providerStatus is required");
        }
        DeliveryAttempt a = new DeliveryAttempt();
        a.id = UUID.randomUUID();
        a.jobId = jobId;
        a.tenantId = tenantId;
        a.attemptNo = attemptNo;
        a.providerStatus = truncate(providerStatus, 32);
        a.providerMessageId = providerMessageId;
        a.latencyMs = latencyMs;
        a.errorMessage = truncate(errorMessage, 255);
        a.createdAt = now;
        return a;
    }

    public boolean isSuccess() {
        return "SENT".equals(providerStatus);
    }

    private static String truncate(String s, int max) {
        return (s == null || s.length() <= max) ? s : s.substring(0, max);
    }
}
