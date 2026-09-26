package com.example.campaign.delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.campaign.campaign.Channel;

class NotificationJobTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration LEASE = Duration.ofSeconds(30);
    private static final int MAX_RETRIES = 3;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID campaignId = UUID.randomUUID();
    private final UUID recipientId = UUID.randomUUID();

    private NotificationJob job;

    @BeforeEach
    void setUp() {
        job = NotificationJob.create(tenantId, campaignId, recipientId, Channel.SMS, NOW);
    }

    @Test
    void create_startsPendingAndDueNow() {
        assertEquals(JobStatus.PENDING, job.getStatus());
        assertEquals(0, job.getRetryCount());
        assertEquals(NOW, job.getNextAttemptAt());
        assertEquals(tenantId + ":" + campaignId + ":" + recipientId + ":SMS", job.getIdempotencyKey());
    }

    @Test
    void create_sameInputs_giveSameIdempotencyKey() {
        // This is what makes re-running fan-out safe: same recipient -> same key -> DB unique constraint blocks the duplicate.
        NotificationJob again = NotificationJob.create(tenantId, campaignId, recipientId, Channel.SMS, NOW);
        assertEquals(job.getIdempotencyKey(), again.getIdempotencyKey());
    }

    //happy path
    @Test
    void startProcessing_setsLease() {
        job.startProcessing(NOW, LEASE);

        assertEquals(JobStatus.PROCESSING, job.getStatus());
        assertEquals(NOW.plus(LEASE), job.getLockedUntil());
    }

    @Test
    void markSent_afterProcessing_isSentAndLeaseCleared() {
        job.startProcessing(NOW, LEASE);
        job.markSent(NOW);

        assertEquals(JobStatus.SENT, job.getStatus());
        assertNull(job.getLockedUntil());
    }

    //failure path
    @Test
    void firstFailure_goesBackToPendingWithBackoff() {
        job.startProcessing(NOW, LEASE);
        job.recordFailure("provider 503", MAX_RETRIES, NOW);

        assertEquals(JobStatus.PENDING, job.getStatus());
        assertEquals(1, job.getRetryCount());
        assertEquals(NOW.plusSeconds(2), job.getNextAttemptAt()); // 2^1 seconds
        assertEquals("provider 503", job.getLastError());
    }

    @Test
    void reachingMaxRetries_isFailed() {
        failOnce();
        failOnce();
        failOnce(); // 3rd failure == MAX_RETRIES

        assertEquals(JobStatus.FAILED, job.getStatus());
        assertEquals(3, job.getRetryCount());
        assertNull(job.getNextAttemptAt());
    }

    @Test
    void backoff_growsExponentially() {
        assertEquals(Duration.ofSeconds(2), NotificationJob.backoffFor(1));
        assertEquals(Duration.ofSeconds(4), NotificationJob.backoffFor(2));
        assertEquals(Duration.ofSeconds(8), NotificationJob.backoffFor(3));
    }

    @Test
    void backoff_isCappedAtFiveMinutes() {
        assertEquals(Duration.ofMinutes(5), NotificationJob.backoffFor(20));
        assertEquals(Duration.ofMinutes(5), NotificationJob.backoffFor(100)); // no overflow
    }

    //rule engine
    @Test
    void skip_isTerminalWithReason() {
        job.skip("Recipient unsubscribed", NOW);

        assertEquals(JobStatus.SKIPPED, job.getStatus());
        assertEquals("Recipient unsubscribed", job.getLastError());
    }

    @Test
    void delayUntil_doesNotCountAsRetry() {
        Instant eightAm = NOW.plus(Duration.ofHours(8));
        job.delayUntil(eightAm, NOW);

        assertEquals(JobStatus.PENDING, job.getStatus());
        assertEquals(eightAm, job.getNextAttemptAt());
        assertEquals(0, job.getRetryCount());
    }

    //retry failure
    @Test
    void requeue_failedJob_getsFreshRetryBudget() {
        failOnce();
        failOnce();
        failOnce();

        job.requeue(NOW);

        assertEquals(JobStatus.PENDING, job.getStatus());
        assertEquals(0, job.getRetryCount());
        assertEquals(NOW, job.getNextAttemptAt());
    }

    //illegal state transitions
    @Test
    void markSent_whilePending_throws() {
        assertThrows(IllegalStateException.class, () -> job.markSent(NOW));
    }

    @Test
    void startProcessing_twice_throws() {
        // Guards against two workers sending the same job.
        job.startProcessing(NOW, LEASE);
        assertThrows(IllegalStateException.class, () -> job.startProcessing(NOW, LEASE));
    }

    @Test
    void requeue_whilePending_throws() {
        assertThrows(IllegalStateException.class, () -> job.requeue(NOW));
    }

    @Test
    void skip_afterSent_throws() {
        job.startProcessing(NOW, LEASE);
        job.markSent(NOW);
        assertThrows(IllegalStateException.class, () -> job.skip("too late", NOW));
    }

    @Test
    void failPermanently_skipsRemainingRetries() {
        job.startProcessing(NOW, LEASE);
        job.failPermanently("HTTP_400", NOW);

        assertEquals(JobStatus.FAILED, job.getStatus());
        assertEquals(1, job.getRetryCount()); // well below MAX_RETRIES: retrying a 400 is pointless
        assertEquals("HTTP_400", job.getLastError());
    }

    //helpers
    private void failOnce() {
        job.startProcessing(NOW, LEASE);
        job.recordFailure("provider 503", MAX_RETRIES, NOW);
    }
}
