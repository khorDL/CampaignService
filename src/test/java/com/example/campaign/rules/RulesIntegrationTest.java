package com.example.campaign.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.campaign.TestcontainersConfiguration;
import com.example.campaign.campaign.CampaignService;
import com.example.campaign.campaign.Channel;
import com.example.campaign.delivery.DeliveryWorker;
import com.example.campaign.delivery.DeliveryTestSupport;
import com.example.campaign.outbox.OutboxPublisher;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class RulesIntegrationTest {

    @Autowired CampaignService campaigns;
    @Autowired OutboxPublisher outbox;
    @Autowired DeliveryWorker worker;
    @Autowired JdbcTemplate jdbc;

    @Test
    void optOutAfterFanOut_isStillHonoured_atSendTime() {
        String csv = csv("late", 3);
        UUID id = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Hi", false, csv);
        // Jobs are already PENDING. Now the customer unsubscribes, before the worker gets to them.
        jdbc.update("INSERT INTO suppression_entry (id, tenant_id, recipient_ref, channel) VALUES (gen_random_uuid(), ?, ?, 'SMS')",
                DeliveryTestSupport.ACME, refOf(csv, 1));

        worker.runOnce();

        assertEquals(2, jobs(id, "SENT"));
        assertEquals("Recipient unsubscribed", jdbc.queryForObject("""
                SELECT j.last_error FROM notification_job j JOIN recipient r ON r.id = j.recipient_id
                WHERE j.campaign_id = ? AND r.recipient_ref = ? AND j.status = 'SKIPPED'""", String.class, id, refOf(csv, 1)));
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM delivery_attempt a JOIN notification_job j ON j.id = a.job_id
                JOIN recipient r ON r.id = j.recipient_id
                WHERE j.campaign_id = ? AND r.recipient_ref = ?""", Long.class, id, refOf(csv, 1))); // provider never called
    }

    @Test
    void sameCampaignUploadedTwice_secondCopyIsDiscarded() {
        String csv = csv("dup", 2);
        UUID first = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Flash sale today", false, csv);
        worker.runOnce();
        assertEquals(2, jobs(first, "SENT"));

        // The tenant uploads the exact same campaign again a minute later.
        UUID second = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Flash sale today", false, csv);
        worker.runOnce();

        assertEquals(2, jobs(second, "SKIPPED"));
        assertEquals("Duplicate: exact message sent in last 5 mins", jdbc.queryForObject(
                "SELECT DISTINCT last_error FROM notification_job WHERE campaign_id = ?", String.class, second));
    }

    @Test
    void sameRecipients_differentMessage_isNotADuplicate() {
        String csv = csv("diff", 2);
        UUID first = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Message A", false, csv);
        worker.runOnce();
        UUID second = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Message B", false, csv);
        worker.runOnce();

        assertEquals(2, jobs(first, "SENT"));
        assertEquals(2, jobs(second, "SENT"));
    }

    private static String csv(String tag, int n) {
        String prefix = tag + "-" + UUID.randomUUID().toString().substring(0, 6);
        long base = ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);
        StringBuilder sb = new StringBuilder("recipientId,email,phone\n");
        for (int i = 1; i <= n; i++) {
            sb.append(prefix).append('-').append(i).append(",,+601").append(base + i).append('\n');
        }
        return sb.toString();
    }

    private static String refOf(String csv, int row) {
        return csv.split("\n")[row].split(",")[0];
    }

    private long jobs(UUID campaignId, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM notification_job WHERE campaign_id = ? AND status = ?",
                Long.class, campaignId, status);
    }
}
