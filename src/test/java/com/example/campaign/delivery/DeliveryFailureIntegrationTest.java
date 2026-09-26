package com.example.campaign.delivery;

import static com.example.campaign.delivery.DeliveryTestSupport.attempts;
import static com.example.campaign.delivery.DeliveryTestSupport.createRunningCampaign;
import static com.example.campaign.delivery.DeliveryTestSupport.delivered;
import static com.example.campaign.delivery.DeliveryTestSupport.jobs;
import static com.example.campaign.delivery.DeliveryTestSupport.unique;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import com.example.campaign.TestcontainersConfiguration;
import com.example.campaign.campaign.CampaignService;
import com.example.campaign.campaign.Channel;
import com.example.campaign.outbox.OutboxPublisher;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "app.provider.failure-rate-min=1",
        "app.provider.failure-rate-max=1",
        "app.delivery.max-retries=2"
})
class DeliveryFailureIntegrationTest {

    @Autowired CampaignService campaigns;
    @Autowired OutboxPublisher outbox;
    @Autowired DeliveryWorker worker;
    @Autowired JdbcTemplate jdbc;

    @Test
    void failure_isRetriedWithBackoff_thenFailedAtMaxRetries() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.SMS, "Hi", unique(), 4);

        worker.runOnce();
        // 1st failure: back to PENDING, retry 1, scheduled 2 s later (2^1)
        assertEquals(4, jobs(jdbc, id, "PENDING"));
        assertEquals(4, jdbc.queryForObject("""
                SELECT count(*) FROM notification_job WHERE campaign_id = ? AND retry_count = 1
                  AND last_error LIKE 'HTTP_5%' AND next_attempt_at = updated_at + interval '2 seconds'""", Long.class, id));

        worker.runOnce(); // not due yet: backoff holds them back
        assertEquals(4, attempts(jdbc, id));

        jdbc.update("UPDATE notification_job SET next_attempt_at = now() - interval '1 minute' WHERE campaign_id = ?", id); // time passes (-1 min: DB and JVM clocks can differ slightly)
        worker.runOnce();

        // 2nd failure = max-retries (2): FAILED for good
        assertEquals(4, jobs(jdbc, id, "FAILED"));
        assertEquals(8, attempts(jdbc, id));
        assertEquals(0, delivered(jdbc, id));
        assertEquals(4, jdbc.queryForObject("""
                SELECT count(*) FROM outbox_event e JOIN notification_job j ON j.id = e.aggregate_id
                WHERE j.campaign_id = ? AND e.type = 'NotificationFailed'""", Long.class, id));
    }

    @Test
    void manyFailures_openTheCircuit_andCallsStop() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.EMAIL, "Hi", unique(), 12);

        worker.runOnce(); // 12 calls, 100% failed (>= 10 calls, >= 50%)
        assertEquals(CircuitBreaker.State.OPEN, worker.circuitState(Channel.EMAIL));
        long attemptsWhenOpened = attempts(jdbc, id);
        assertTrue(attemptsWhenOpened >= 10);

        jdbc.update("UPDATE notification_job SET next_attempt_at = now() - interval '1 minute' WHERE campaign_id = ?", id);
        worker.runOnce(); // circuit open: the provider is not called at all

        assertEquals(attemptsWhenOpened, attempts(jdbc, id));
        assertEquals(12, jobs(jdbc, id, "PENDING")); // waiting, not failed
    }
}
