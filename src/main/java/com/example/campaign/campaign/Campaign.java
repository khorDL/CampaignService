package com.example.campaign.campaign;

import com.example.campaign.shared.NewAwareEntity;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.example.campaign.shared.TenantId;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "campaign")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Campaign extends NewAwareEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", length = 16, nullable = false)
    private Channel channel;

    @Column(name = "template", nullable = false, columnDefinition = "TEXT")
    private String template;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 16, nullable = false)
    private CampaignStatus status;

    @Column(name = "schedule_time")
    private OffsetDateTime scheduleTime;

    @Column(name = "transactional", nullable = false)
    private boolean transactional;

    @Column(name = "total_recipients", nullable = false)
    private int totalRecipients;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "correlation_id", length = 64, updatable = false)
    private String correlationId;

    public static Campaign create(TenantId tenantId, String name, Channel channel, String template,
                                  OffsetDateTime scheduleTime, boolean transactional, Instant now) {
        if (name == null || name.isBlank() || name.length() > 255) {
            throw new IllegalArgumentException("name is required (max 255 chars)");
        }
        if (template == null || template.isBlank()) {
            throw new IllegalArgumentException("template is required");
        }
        if (channel == null) {
            throw new IllegalArgumentException("channel is required");
        }
        Campaign c = new Campaign();
        c.id = UUID.randomUUID();
        c.tenantId = tenantId.value();
        c.name = name.trim();
        c.channel = channel;
        c.template = template;
        c.status = CampaignStatus.SCHEDULED;
        c.scheduleTime = scheduleTime; // null = send now
        c.transactional = transactional;
        c.totalRecipients = 0;
        c.createdAt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        return c;
    }

    public void traceWith(String requestCorrelationId) {
        if (this.correlationId == null && requestCorrelationId != null && !requestCorrelationId.isBlank()) {
            this.correlationId = requestCorrelationId.length() > 64
                    ? requestCorrelationId.substring(0, 64) : requestCorrelationId;
        }
    }

    public void recordRecipients(int count) {
        if (status != CampaignStatus.SCHEDULED) {
            throw new IllegalStateException("Recipients can only be recorded while SCHEDULED");
        }
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0");
        }
        this.totalRecipients = count;
    }

    public boolean isDue(Instant now) {
        return scheduleTime == null || !scheduleTime.toInstant().isAfter(now);
    }

    public void markRunning() {
        if (status != CampaignStatus.SCHEDULED) {
            throw new IllegalStateException(
                    "Cannot mark RUNNING from " + status + "; expected SCHEDULED");
        }
        this.status = CampaignStatus.RUNNING;
    }

    public void markCompleted() {
        if (status != CampaignStatus.RUNNING) {
            throw new IllegalStateException(
                    "Cannot mark COMPLETED from " + status + "; expected RUNNING");
        }
        this.status = CampaignStatus.COMPLETED;
    }

    public void markFailed() {
        if (status == CampaignStatus.COMPLETED) {
            throw new IllegalStateException("Cannot mark FAILED from COMPLETED");
        }
        this.status = CampaignStatus.FAILED;
    }

    public void finish(long sent, long failed) {
        if (sent == 0 && failed > 0) {
            markFailed();
        } else {
            markCompleted();
        }
    }

    public void checkCanRetry() {
        if (status == CampaignStatus.SCHEDULED) {
            throw new IllegalCampaignStateException("Campaign has not started yet; there is nothing to retry");
        }
    }

    public void reopenForRetry(int requeuedJobs) {
        checkCanRetry();
        if (requeuedJobs > 0 && (status == CampaignStatus.COMPLETED || status == CampaignStatus.FAILED)) {
            this.status = CampaignStatus.RUNNING;
        }
    }
}
