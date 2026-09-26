package com.example.campaign.delivery;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.example.campaign.shared.LogContext;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.campaign.campaign.Channel;
import com.example.campaign.delivery.JobClaimer.ClaimedJob;
import com.example.campaign.rules.DeliveryContext;
import com.example.campaign.rules.RuleDecision;
import com.example.campaign.rules.RuleEngine;
import com.example.campaign.shared.TokenBucket;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

@Component
public class DeliveryWorker implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);
    private static final int HALF_OPEN_TRIAL_CALLS = 3;

    private final JobClaimer claimer;
    private final ProviderClient provider;
    private final DeliveryRecorder recorder;
    private final RuleEngine rules;
    private final DeliveryProperties props;
    private final Clock clock;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<Channel, TokenBucket> rateLimiters = new EnumMap<>(Channel.class);
    private final Map<Channel, CircuitBreaker> breakers = new EnumMap<>(Channel.class);

    public DeliveryWorker(JobClaimer claimer, ProviderClient provider, DeliveryRecorder recorder,
                          RuleEngine rules, DeliveryProperties props, Clock clock) {
        this.claimer = claimer;
        this.provider = provider;
        this.recorder = recorder;
        this.rules = rules;
        this.props = props;
        this.clock = clock;

        CircuitBreakerConfig breakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)            // normal failure rate is ~20%
                .waitDurationInOpenState(Duration.ofSeconds(props.circuitOpenSeconds()))
                .permittedNumberOfCallsInHalfOpenState(HALF_OPEN_TRIAL_CALLS)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
        for (Channel c : Channel.values()) {
            rateLimiters.put(c, TokenBucket.perMinute(props.rateLimitPerMinute()));
            breakers.put(c, CircuitBreaker.of("provider-" + c.name().toLowerCase(), breakerConfig));
        }
    }

    @Scheduled(fixedDelayString = "${app.delivery.poll-interval-ms:500}")
    public void poll() {
        runOnce();
    }

    public int runOnce() {
        Instant now = clock.instant();
        List<Future<?>> inFlight = new ArrayList<>();

        for (Channel channel : Channel.values()) {
            CircuitBreaker breaker = breakers.get(channel);
            if (breaker.getState() == CircuitBreaker.State.OPEN) {
                continue;
            }
            TokenBucket bucket = rateLimiters.get(channel);
            int capacity = (int) Math.min(bucket.availableTokens(), props.batchSize());
            if (breaker.getState() == CircuitBreaker.State.HALF_OPEN) {
                capacity = Math.min(capacity, HALF_OPEN_TRIAL_CALLS);
            }
            if (capacity == 0) {
                continue;
            }

            List<ClaimedJob> claimed = claimer.claim(channel, capacity, now, Duration.ofSeconds(props.leaseSeconds()));
            for (ClaimedJob job : claimed) {
                inFlight.add(executor.submit(() -> deliver(job, breaker, bucket)));
            }
        }

        for (Future<?> f : inFlight) {
            try {
                f.get(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException | java.util.concurrent.TimeoutException e) {
                log.error("Delivery task failed; the lease reaper will recover its job", e);
            }
        }
        return inFlight.size();
    }

    private void deliver(ClaimedJob job, CircuitBreaker breaker, TokenBucket bucket) {
        try (var ignored = LogContext.with("tenantId", job.tenantId(), "campaignId", job.campaignId(),
                "notificationId", job.jobId(), "correlationId", job.correlationId())) {
            // Business rules first: a skipped/delayed message costs no provider call and no rate-limit token.
            RuleDecision decision = rules.evaluate(new DeliveryContext(job.tenantId(), job.campaignId(), job.jobId(),
                    job.recipientRef(), job.channel(), job.to(), job.phone(), job.timezone(), job.message(),
                    job.contentHash(), job.transactional(), clock.instant()));
            if (!decision.allowed()) {
                recorder.record(job, new SendResult.Blocked(decision), null);
                return;
            }

            bucket.tryConsume(); // always succeeds: this tick never claimed more than availableTokens()
            if (!breaker.tryAcquirePermission()) {
                recorder.record(job, new SendResult.CircuitOpen(Duration.ofSeconds(props.circuitOpenSeconds())), null);
                return;
            }
            long start = System.nanoTime();
            SendResult result = provider.send(job.channel(), job.idempotencyKey(), job.to(), job.message(),
                    job.tenantId(), job.jobId());
            long elapsed = System.nanoTime() - start;

            // Only provider-health signals feed the breaker. A 429 or a 400 says nothing about an outage.
            switch (result) {
                case SendResult.Sent s -> breaker.onSuccess(elapsed, TimeUnit.NANOSECONDS);
                case SendResult.Retryable f -> breaker.onError(elapsed, TimeUnit.NANOSECONDS,
                        new IllegalStateException(f.code()));
                default -> breaker.releasePermission();
            }
            recorder.record(job, result, (int) TimeUnit.NANOSECONDS.toMillis(elapsed));
        }
    }

    public CircuitBreaker.State circuitState(Channel channel) {
        return breakers.get(channel).getState();
    }

    @Override
    public void destroy() {
        executor.close(); // on shutdown: finish in-flight sends, then stop
    }
}
