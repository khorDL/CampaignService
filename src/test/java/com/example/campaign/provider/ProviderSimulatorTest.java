package com.example.campaign.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.campaign.campaign.Channel;
import com.example.campaign.provider.ProviderSimulator.Outcome;
import com.example.campaign.provider.ProviderSimulator.SendCommand;
import com.example.campaign.shared.TokenBucket;

class ProviderSimulatorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private final ProviderProperties props = new ProviderProperties(50, 200, 0.20, 0.20, 100);
    private final FakeRandom random = new FakeRandom();
    private final List<Duration> sleeps = new ArrayList<>();
    private final AtomicNanos nanos = new AtomicNanos();
    private ProviderMessageStore store;
    private ProviderSimulator simulator;

    @BeforeEach
    void setUp() {
        store = mock(ProviderMessageStore.class);
        when(store.findByKey(anyString())).thenReturn(Optional.empty());
        when(store.saveOnce(any(), anyString(), any(), any(), anyString(), anyString(), any()))
                .thenAnswer(inv -> new ProviderMessageStore.Stored(UUID.randomUUID(), false));

        Map<Channel, TokenBucket> buckets = new EnumMap<>(Channel.class);
        for (Channel c : Channel.values()) {
            buckets.put(c, new TokenBucket(100, Duration.ofMinutes(1), nanos::get));
        }
        simulator = new ProviderSimulator(props, store, random, sleeps::add, CLOCK, buckets);
    }

    @Test
    void success_isStoredAndAccepted() throws Exception {
        random.nextDouble = 0.9; // 0.9 >= 20% failure chance -> success

        Outcome outcome = simulator.send(cmd(Channel.SMS, "k1"));

        Outcome.Accepted accepted = assertInstanceOf(Outcome.Accepted.class, outcome);
        assertFalse(accepted.duplicate());
        verify(store).saveOnce(any(), anyString(), any(), any(), anyString(), anyString(), any());
    }

    @Test
    void failure_isReported_andNothingIsStored() throws Exception {
        random.nextDouble = 0.1; // 0.1 < 20% -> failure

        Outcome outcome = simulator.send(cmd(Channel.SMS, "k1"));

        Outcome.Failed failed = assertInstanceOf(Outcome.Failed.class, outcome);
        assertTrue(failed.httpStatus() == 500 || failed.httpStatus() == 503);
        verify(store, never()).saveOnce(any(), anyString(), any(), any(), anyString(), anyString(), any());
    }

    @Test
    void latency_isBetweenMinAndMax() throws Exception {
        random.nextInt = 137;
        random.nextDouble = 0.9;

        simulator.send(cmd(Channel.EMAIL, "k1"));

        assertEquals(List.of(Duration.ofMillis(137)), sleeps);
        assertEquals(50, random.lastOrigin);
        assertEquals(201, random.lastBound); // nextInt bound is exclusive: 50..200 inclusive
    }

    @Test
    void duplicateKey_returnsOriginal_withoutDeliveringAgain() throws Exception {
        UUID original = UUID.randomUUID();
        when(store.findByKey("k1")).thenReturn(Optional.of(original));

        Outcome.Accepted accepted = assertInstanceOf(Outcome.Accepted.class, simulator.send(cmd(Channel.SMS, "k1")));

        assertEquals(original, accepted.providerMessageId());
        assertTrue(accepted.duplicate());
        assertTrue(sleeps.isEmpty()); // answered immediately
        verify(store, never()).saveOnce(any(), anyString(), any(), any(), anyString(), anyString(), any());
    }

    @Test
    void the101stRequestInAMinute_isRateLimited_perChannel() throws Exception {
        random.nextDouble = 0.9;
        for (int i = 0; i < 100; i++) {
            assertInstanceOf(Outcome.Accepted.class, simulator.send(cmd(Channel.SMS, "k" + i)));
        }

        Outcome.RateLimited limited = assertInstanceOf(Outcome.RateLimited.class, simulator.send(cmd(Channel.SMS, "k100")));
        assertEquals(600, limited.retryAfter().toMillis());

        // Other channels have their own bucket.
        assertInstanceOf(Outcome.Accepted.class, simulator.send(cmd(Channel.EMAIL, "e1")));

        // 600 ms later one SMS token is back.
        nanos.value += Duration.ofMillis(600).toNanos();
        assertInstanceOf(Outcome.Accepted.class, simulator.send(cmd(Channel.SMS, "k101")));
    }

    @Test
    void overManyRequests_failureRateIsRoughly20Percent() throws Exception {
        // Real randomness here, 4000 sends spread over time so the rate limit doesn't interfere.
        ProviderSimulator realRandom = new ProviderSimulator(new ProviderProperties(0, 0, 0.15, 0.25, 100_000),
                store, RandomGenerator.of("L64X128MixRandom"), d -> { }, CLOCK,
                Map.of(Channel.SMS, new TokenBucket(100_000, Duration.ofMinutes(1), nanos::get)));
        int failures = 0;
        int n = 4000;
        for (int i = 0; i < n; i++) {
            if (realRandom.send(cmd(Channel.SMS, "r" + i)) instanceof Outcome.Failed) {
                failures++;
            }
        }
        double rate = (double) failures / n;
        assertTrue(rate > 0.15 && rate < 0.25, "failure rate was " + rate);
    }

    private static SendCommand cmd(Channel channel, String key) {
        return new SendCommand(channel, key, "+60123456789", "Hello", UUID.randomUUID(), UUID.randomUUID());
    }

    private static final class FakeRandom implements RandomGenerator {
        double nextDouble = 0.5;
        int nextInt = 100;
        int lastOrigin;
        int lastBound;

        @Override public long nextLong() { return 0; }
        @Override public double nextDouble() { return nextDouble; }
        @Override public boolean nextBoolean() { return true; }
        @Override public int nextInt(int origin, int bound) {
            lastOrigin = origin;
            lastBound = bound;
            return nextInt;
        }
    }

    private static final class AtomicNanos {
        long value;
        long get() { return value; }
    }
}
