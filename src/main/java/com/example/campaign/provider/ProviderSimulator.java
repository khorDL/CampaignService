package com.example.campaign.provider;

import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.example.campaign.campaign.Channel;
import com.example.campaign.shared.PiiMasker;
import com.example.campaign.shared.TokenBucket;

public class ProviderSimulator {

    private static final Logger log = LoggerFactory.getLogger(ProviderSimulator.class);

    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    public record SendCommand(Channel channel, String idempotencyKey, String to, String message,
                              UUID tenantId, UUID notificationId) {
    }

    public sealed interface Outcome {
        record Accepted(UUID providerMessageId, boolean duplicate) implements Outcome {
        }

        record RateLimited(Duration retryAfter) implements Outcome {
        }

        record Failed(int httpStatus, String reason) implements Outcome {
        }
    }

    private final ProviderProperties props;
    private final ProviderMessageStore store;
    private final RandomGenerator random;
    private final Sleeper sleeper;
    private final Clock clock;
    private final Map<Channel, TokenBucket> buckets = new EnumMap<>(Channel.class);

    public ProviderSimulator(ProviderProperties props, ProviderMessageStore store, RandomGenerator random,
                             Sleeper sleeper, Clock clock, Map<Channel, TokenBucket> buckets) {
        this.props = props;
        this.store = store;
        this.random = random;
        this.sleeper = sleeper;
        this.clock = clock;
        this.buckets.putAll(buckets);
    }

    public Outcome send(SendCommand cmd) throws InterruptedException {
        TokenBucket bucket = buckets.get(cmd.channel());
        if (!bucket.tryConsume()) {
            Duration retryAfter = bucket.timeUntilNextToken();
            log.warn("Provider rate limited channel={} idempotencyKey={} retryAfterMs={}",
                    cmd.channel(), cmd.idempotencyKey(), retryAfter.toMillis());
            return new Outcome.RateLimited(retryAfter);
        }

        // Already delivered: return the original result.
        Optional<UUID> existing = store.findByKey(cmd.idempotencyKey());
        if (existing.isPresent()) {
            log.info("Provider duplicate ignored channel={} idempotencyKey={} providerMessageId={}",
                    cmd.channel(), cmd.idempotencyKey(), existing.get());
            return new Outcome.Accepted(existing.get(), true);
        }

        // Cheap on virtual threads: a sleeping one holds no OS thread.
        sleeper.sleep(Duration.ofMillis(between(props.latencyMinMs(), props.latencyMaxMs())));

        // The failure chance itself is drawn per request.
        double failureRate = props.failureRateMin()
                + random.nextDouble() * (props.failureRateMax() - props.failureRateMin());
        if (random.nextDouble() < failureRate) {
            boolean serverError = random.nextBoolean();
            int status = serverError ? 500 : 503;
            log.warn("Provider failure channel={} idempotencyKey={} httpStatus={}",
                    cmd.channel(), cmd.idempotencyKey(), status);
            return new Outcome.Failed(status, serverError ? "Internal provider error" : "Provider temporarily unavailable");
        }

        ProviderMessageStore.Stored stored = store.saveOnce(cmd.channel(), cmd.idempotencyKey(), cmd.tenantId(),
                cmd.notificationId(), cmd.to(), cmd.message(), clock.instant());
        log.info("Provider accepted channel={} to={} idempotencyKey={} providerMessageId={} duplicate={}",
                cmd.channel(), PiiMasker.maskAddress(cmd.to()), cmd.idempotencyKey(),
                stored.providerMessageId(), stored.duplicate());
        return new Outcome.Accepted(stored.providerMessageId(), stored.duplicate());
    }

    private int between(int min, int max) {
        return min == max ? min : random.nextInt(min, max + 1);
    }
}
