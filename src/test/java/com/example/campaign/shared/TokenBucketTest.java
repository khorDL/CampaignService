package com.example.campaign.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

class TokenBucketTest {

    // Fake clock: time only moves when the test says so.
    private final AtomicLong nanos = new AtomicLong(0);
    private final TokenBucket bucket = new TokenBucket(100, Duration.ofMinutes(1), nanos::get);

    private void advance(Duration d) {
        nanos.addAndGet(d.toNanos());
    }

    @Test
    void allows100_thenBlocksThe101st() {
        for (int i = 0; i < 100; i++) {
            assertTrue(bucket.tryConsume(), "request " + (i + 1) + " should pass");
        }
        assertFalse(bucket.tryConsume());
    }

    @Test
    void refillsOneTokenEvery600ms() {
        drain();

        advance(Duration.ofMillis(599));
        assertFalse(bucket.tryConsume());   // not yet

        advance(Duration.ofMillis(1));
        assertTrue(bucket.tryConsume());    // 600 ms -> exactly one token
        assertFalse(bucket.tryConsume());
    }

    @Test
    void afterAFullMinute_isFullAgain_butNeverAboveCapacity() {
        drain();
        advance(Duration.ofMinutes(10)); // long idle: must NOT bank 1000 tokens

        assertEquals(100, bucket.availableTokens());
    }

    @Test
    void noBurstAcrossMinuteBoundary() {
        // A "fixed window" counter would allow 100 at 0:59 and 100 more at 1:00.
        advance(Duration.ofSeconds(59));
        drain();
        advance(Duration.ofSeconds(1));

        int allowed = 0;
        while (bucket.tryConsume()) {
            allowed++;
        }
        assertEquals(1, allowed); // only 1 s worth of refill (1.67 tokens -> 1)
    }

    @Test
    void timeUntilNextToken_tellsClientsWhenToRetry() {
        assertEquals(Duration.ZERO, bucket.timeUntilNextToken());
        drain();
        assertEquals(600, bucket.timeUntilNextToken().toMillis()); // compare in ms: double math can be off by 1 ns

        advance(Duration.ofMillis(200));
        assertEquals(400, bucket.timeUntilNextToken().toMillis());
    }

    @Test
    void isThreadSafe_neverGivesOutMoreThanCapacity() throws Exception {
        TokenBucket frozen = new TokenBucket(100, Duration.ofMinutes(1), () -> 0L); // no refill
        AtomicInteger granted = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 1000; i++) {
                pool.submit(() -> {
                    start.await();
                    if (frozen.tryConsume()) {
                        granted.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown(); // 1000 threads race for 100 tokens
        }

        assertEquals(100, granted.get());
    }

    private void drain() {
        while (bucket.tryConsume()) {
            // empty the bucket
        }
    }
}
