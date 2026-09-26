package com.example.campaign.delivery;

import com.example.campaign.shared.NewAwareEntity;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.example.campaign.campaign.Channel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "notification_job")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationJob extends NewAwareEntity {

    static final Duration MAX_BACKOFF = Duration.ofMinutes(5);

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16)
    private Channel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private JobStatus status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "idempotency_key", nullable = false, length = 255, updatable = false)
    private String idempotencyKey;

    @Column(name = "last_error", length = 255)
    private String lastError;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static NotificationJob create(UUID tenantId, UUID campaignId, UUID recipientId,
                                         Channel channel, Instant now) {
        NotificationJob job = new NotificationJob();
        job.id = UUID.randomUUID();
        job.tenantId = tenantId;
        job.campaignId = campaignId;
        job.recipientId = recipientId;
        job.channel = channel;
        job.status = JobStatus.PENDING;
        job.retryCount = 0;
        job.nextAttemptAt = now;
        job.idempotencyKey = buildIdempotencyKey(tenantId, campaignId, recipientId, channel);
        job.createdAt = now;
        job.updatedAt = now;
        return job;
    }

    public static String buildIdempotencyKey(UUID tenantId, UUID campaignId,
                                             UUID recipientId, Channel channel) {
        return tenantId + ":" + campaignId + ":" + recipientId + ":" + channel;
    }

    static Duration backoffFor(int retryCount) {
        if (retryCount >= 30) { // avoid overflowing the shift
            return MAX_BACKOFF;
        }
        Duration d = Duration.ofSeconds(1L << retryCount);
        return d.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : d;
    }

    public void startProcessing(Instant now, Duration lease) {
        requireStatus(JobStatus.PENDING, "start processing");
        this.status = JobStatus.PROCESSING;
        this.lockedUntil = now.plus(lease);
        this.updatedAt = now;
    }

    public void markSent(Instant now) {
        requireStatus(JobStatus.PROCESSING, "mark sent");
        this.status = JobStatus.SENT;
        this.lockedUntil = null;
        this.lastError = null;
        this.updatedAt = now;
    }

    public void recordFailure(String error, int maxRetries, Instant now) {
        requireStatus(JobStatus.PROCESSING, "record failure");
        this.retryCount++;
        this.lastError = truncate(error);
        this.lockedUntil = null;
        this.updatedAt = now;
        if (retryCount < maxRetries) {
            this.status = JobStatus.PENDING;
            this.nextAttemptAt = now.plus(backoffFor(retryCount));
        } else {
            this.status = JobStatus.FAILED;
            this.nextAttemptAt = null;
        }
    }

    public void failPermanently(String error, Instant now) {
        requireStatus(JobStatus.PROCESSING, "fail permanently");
        this.retryCount++;
        this.status = JobStatus.FAILED;
        this.lastError = truncate(error);
        this.lockedUntil = null;
        this.nextAttemptAt = null;
        this.updatedAt = now;
    }

    public boolean isProcessing() {
        return status == JobStatus.PROCESSING;
    }

    public void skip(String reason, Instant now) {
        if (status != JobStatus.PENDING && status != JobStatus.PROCESSING) {
            throw illegal("skip");
        }
        this.status = JobStatus.SKIPPED;
        this.lastError = truncate(reason);
        this.lockedUntil = null;
        this.nextAttemptAt = null;
        this.updatedAt = now;
    }

    public void delayUntil(Instant when, Instant now) {
        if (status != JobStatus.PENDING && status != JobStatus.PROCESSING) {
            throw illegal("delay");
        }
        this.status = JobStatus.PENDING;
        this.nextAttemptAt = when;
        this.lockedUntil = null;
        this.updatedAt = now;
    }

    public void delayUntil(Instant when, String reason, Instant now) {
        delayUntil(when, now);
        this.lastError = truncate(reason);
    }

    public void requeue(Instant now) {
        requireStatus(JobStatus.FAILED, "requeue");
        this.status = JobStatus.PENDING;
        this.retryCount = 0;
        this.nextAttemptAt = now;
        this.updatedAt = now;
    }

    public void assignContentHash(String contentHash) {
        this.contentHash = contentHash;
    }

    private void requireStatus(JobStatus expected, String action) {
        if (status != expected) {
            throw illegal(action);
        }
    }

    private IllegalStateException illegal(String action) {
        return new IllegalStateException(
                "Cannot " + action + " job " + id + " in status " + status);
    }

    private static String truncate(String s) {
        return (s == null || s.length() <= 255) ? s : s.substring(0, 255);
    }
}
