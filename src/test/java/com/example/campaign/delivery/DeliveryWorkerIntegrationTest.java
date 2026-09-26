package com.example.campaign.delivery;

import static com.example.campaign.delivery.DeliveryTestSupport.attempts;
import static com.example.campaign.delivery.DeliveryTestSupport.createRunningCampaign;
import static com.example.campaign.delivery.DeliveryTestSupport.delivered;
import static com.example.campaign.delivery.DeliveryTestSupport.jobs;
import static com.example.campaign.delivery.DeliveryTestSupport.unique;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.campaign.TestcontainersConfiguration;
import com.example.campaign.campaign.CampaignCompletionSweeper;
import com.example.campaign.campaign.CampaignService;
import com.example.campaign.campaign.Channel;
import com.example.campaign.outbox.OutboxPublisher;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class DeliveryWorkerIntegrationTest {

    @Autowired CampaignService campaigns;
    @Autowired OutboxPublisher outbox;
    @Autowired DeliveryWorker worker;
    @Autowired LeaseReaper reaper;
    @Autowired JobClaimer claimer;
    @Autowired CampaignCompletionSweeper sweeper;
    @Autowired JdbcTemplate jdbc;

    @Test
    void pendingJobs_areSent_andRecorded() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.SMS, "Hi {{recipientId}}", unique(), 4);
        assertEquals(4, jobs(jdbc, id, "PENDING"));

        worker.runOnce();

        assertEquals(4, jobs(jdbc, id, "SENT"));
        assertEquals(4, attempts(jdbc, id));   // one DeliveryAttempt per call
        assertEquals(4, delivered(jdbc, id));  // provider "delivered" 4 messages
        assertEquals(4, jdbc.queryForObject("""
                SELECT count(*) FROM outbox_event e JOIN notification_job j ON j.id = e.aggregate_id
                WHERE j.campaign_id = ? AND e.type = 'NotificationSent'""", Long.class, id));
    }

    @Test
    void endToEnd_upload_fanOut_send_complete() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.SMS, "Hi", unique(), 3);

        worker.runOnce();
        sweeper.sweep();

        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM campaign WHERE id = ?", String.class, id));
    }

    @Test
    void twoWorkersClaimingAtOnce_neverGetTheSameJob() throws Exception {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.SMS, "Hi", unique(), 40);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<java.util.List<UUID>> worker = () -> {
            start.await();
            return claimer.claim(Channel.SMS, 40, java.time.Instant.now(), java.time.Duration.ofMinutes(1))
                    .stream().filter(j -> j.campaignId().equals(id)).map(JobClaimer.ClaimedJob::jobId).toList();
        };

        java.util.List<UUID> a;
        java.util.List<UUID> b;
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var fa = pool.submit(worker);
            var fb = pool.submit(worker);
            start.countDown(); // both claim at the same moment
            a = fa.get();
            b = fb.get();
        }

        java.util.Set<UUID> overlap = new java.util.HashSet<>(a);
        overlap.retainAll(b);
        assertEquals(java.util.Set.of(), overlap);  // SKIP LOCKED: no job handed out twice
        assertEquals(40, a.size() + b.size());      // and none lost
    }

    @Test
    void templateIsRendered_perRecipient() {
        String prefix = unique();
        UUID id = createRunningCampaign(campaigns, outbox, Channel.EMAIL, "Hello {{recipientId}}!", prefix, 1);

        worker.runOnce();

        assertEquals("Hello " + prefix + "-1!", jdbc.queryForObject("""
                SELECT m.body FROM provider_message m JOIN notification_job j ON j.id = m.notification_id
                WHERE j.campaign_id = ?""", String.class, id));
        assertEquals(prefix + "1@example.com", jdbc.queryForObject("""
                SELECT m.to_address FROM provider_message m JOIN notification_job j ON j.id = m.notification_id
                WHERE j.campaign_id = ?""", String.class, id));
    }

    @Test
    void crashAfterProviderAccepted_isNotSentTwice() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.SMS, "Hi", unique(), 1);
        UUID jobId = jdbc.queryForObject("SELECT id FROM notification_job WHERE campaign_id = ?", UUID.class, id);
        String key = jdbc.queryForObject("SELECT idempotency_key FROM notification_job WHERE id = ?", String.class, jobId);

        // Simulate: a previous worker sent it, the provider delivered it, then the worker crashed
        // before saving "SENT". The job is still PENDING in our DB (the reaper put it back).
        jdbc.update("""
                INSERT INTO provider_message (id, channel, idempotency_key, tenant_id, notification_id, to_address, body)
                VALUES (gen_random_uuid(), 'SMS', ?, ?, ?, '+60100000001', 'Hi')""",
                key, DeliveryTestSupport.ACME, jobId);

        worker.runOnce();

        assertEquals(1, jobs(jdbc, id, "SENT"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM provider_message WHERE idempotency_key = ?", Long.class, key)); // still ONE
        assertEquals("duplicate: already delivered earlier", jdbc.queryForObject(
                "SELECT error_message FROM delivery_attempt WHERE job_id = ?", String.class, jobId));
    }

    @Test
    void reaper_reclaimsJobsWhoseWorkerDied() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.PUSH, "Hi", unique(), 2);
        // Simulate a worker that claimed a job and then crashed: PROCESSING with an expired lease.
        jdbc.update("""
                UPDATE notification_job SET status = 'PROCESSING', locked_until = now() - interval '1 minute'
                WHERE id = (SELECT id FROM notification_job WHERE campaign_id = ? LIMIT 1)""", id);

        int reclaimed = reaper.reclaimExpired();

        assertEquals(true, reclaimed >= 1);
        assertEquals(2, jobs(jdbc, id, "PENDING"));
        worker.runOnce();
        assertEquals(2, jobs(jdbc, id, "SENT"));
    }

    @Test
    void jobsWithLiveLease_areNotReclaimed() {
        UUID id = createRunningCampaign(campaigns, outbox, Channel.PUSH, "Hi", unique(), 1);
        jdbc.update("""
                UPDATE notification_job SET status = 'PROCESSING', locked_until = now() + interval '1 minute'
                WHERE campaign_id = ?""", id);

        reaper.reclaimExpired();

        assertEquals(1, jobs(jdbc, id, "PROCESSING")); // a live worker still owns it
    }
}
