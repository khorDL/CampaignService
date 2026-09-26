package com.example.campaign.delivery;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.campaign.delivery.JobClaimer.ClaimedJob;
import com.example.campaign.outbox.OutboxEvent;
import com.example.campaign.outbox.OutboxEventRepository;
import com.example.campaign.rules.RuleDecision;
import com.example.campaign.shared.LogContext;

@Component
public class DeliveryRecorder {

    private static final Logger log = LoggerFactory.getLogger(DeliveryRecorder.class);

    public static final String NOTIFICATION_SENT = "NotificationSent";
    public static final String NOTIFICATION_FAILED = "NotificationFailed";

    private final NotificationJobRepository jobs;
    private final DeliveryAttemptRepository attempts;
    private final OutboxEventRepository outbox;
    private final DeliveryProperties props;
    private final Clock clock;

    public DeliveryRecorder(NotificationJobRepository jobs, DeliveryAttemptRepository attempts,
                            OutboxEventRepository outbox, DeliveryProperties props, Clock clock) {
        this.jobs = jobs;
        this.attempts = attempts;
        this.outbox = outbox;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public void record(ClaimedJob claimed, SendResult result, Integer latencyMs) {
        Instant now = clock.instant();
        NotificationJob job = jobs.findById(claimed.jobId()).orElseThrow();

        boolean providerWasCalled = !(result instanceof SendResult.CircuitOpen || result instanceof SendResult.Blocked);
        if (providerWasCalled) { // an attempt row means "we called the provider"
            attempts.save(DeliveryAttempt.record(job.getId(), job.getTenantId(),
                    (int) attempts.countByJobId(job.getId()) + 1,
                    statusCode(result), providerMessageId(result), latencyMs, detail(result), now));
        }

        if (job.getStatus() == JobStatus.PENDING) {
            // Our lease expired and the reaper put it back, but we DO have the answer. Take it back.
            job.startProcessing(now, Duration.ZERO);
        }
        if (!job.isProcessing()) {
            log.warn("Result arrived for a job that is already {} tenantId={} campaignId={} notificationId={}",
                    job.getStatus(), job.getTenantId(), job.getCampaignId(), job.getId());
            return;
        }

        switch (result) {
            case SendResult.Sent s -> {
                job.markSent(now);
                event(job, NOTIFICATION_SENT, now);
            }
            case SendResult.RateLimited r -> job.delayUntil(now.plus(r.retryAfter()), now);
            case SendResult.CircuitOpen c -> job.delayUntil(now.plus(c.retryAfter()), now);
            case SendResult.Retryable f -> {
                job.recordFailure(f.code(), props.maxRetries(), now);
                if (job.getStatus() == JobStatus.FAILED) {
                    event(job, NOTIFICATION_FAILED, now);
                }
            }
            case SendResult.Permanent p -> {
                job.failPermanently(p.code(), now);
                event(job, NOTIFICATION_FAILED, now);
            }
            case SendResult.Blocked b -> {
                RuleDecision d = b.decision();
                switch (d.action()) {
                    // SKIP and DISCARD both end as SKIPPED; the reason tells them apart.
                    case SKIP, DISCARD -> job.skip(d.reason(), now);
                    case DELAY -> job.delayUntil(d.delayUntil(), d.reason(), now);
                    case ALLOW -> throw new IllegalStateException("ALLOW is never a Blocked result");
                }
            }
        }

        // No PII (no address, no message body); the ids come from DeliveryWorker's log context.
        try (var ignored = LogContext.with("retryCount", job.getRetryCount(), "status", job.getStatus(),
                "channel", job.getChannel(), "outcome", statusCode(result))) {
            log.info("Delivery result tenantId={} campaignId={} notificationId={} channel={} retryCount={} status={} outcome={} latencyMs={}",
                    job.getTenantId(), job.getCampaignId(), job.getId(), job.getChannel(), job.getRetryCount(),
                    job.getStatus(), statusCode(result), latencyMs);
        }
    }

    private void event(NotificationJob job, String type, Instant now) {
        String payload = "{\"notificationId\":\"" + job.getId() + "\",\"campaignId\":\"" + job.getCampaignId()
                + "\",\"tenantId\":\"" + job.getTenantId() + "\",\"channel\":\"" + job.getChannel()
                + "\",\"retryCount\":" + job.getRetryCount() + "}";
        outbox.save(OutboxEvent.pending("NotificationJob", job.getId(), type, payload, now));
    }

    private static String statusCode(SendResult r) {
        return switch (r) {
            case SendResult.Sent s -> "SENT";
            case SendResult.RateLimited x -> "RATE_LIMITED";
            case SendResult.CircuitOpen x -> "CIRCUIT_OPEN";
            case SendResult.Retryable f -> f.code();
            case SendResult.Permanent p -> p.code();
            case SendResult.Blocked b -> "RULE_" + b.decision().rule() + "_" + b.decision().action();
        };
    }

    private static String providerMessageId(SendResult r) {
        return r instanceof SendResult.Sent s ? s.providerMessageId().toString() : null;
    }

    private static String detail(SendResult r) {
        return switch (r) {
            case SendResult.Sent s -> s.duplicate() ? "duplicate: already delivered earlier" : null;
            case SendResult.RateLimited x -> "retry after " + x.retryAfter().toMillis() + " ms";
            case SendResult.CircuitOpen x -> null;
            case SendResult.Retryable f -> f.detail();
            case SendResult.Permanent p -> p.detail();
            case SendResult.Blocked b -> b.decision().reason();
        };
    }
}
