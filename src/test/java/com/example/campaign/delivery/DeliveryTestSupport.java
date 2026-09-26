package com.example.campaign.delivery;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.jdbc.core.JdbcTemplate;

import com.example.campaign.campaign.CampaignService;
import com.example.campaign.campaign.CampaignService.CreateCampaignCommand;
import com.example.campaign.campaign.Channel;
import com.example.campaign.outbox.OutboxPublisher;
import com.example.campaign.shared.TenantContext;
import com.example.campaign.shared.TenantId;

public final class DeliveryTestSupport {

    public static final UUID ACME = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private DeliveryTestSupport() {
    }

    public static UUID createRunningCampaign(CampaignService campaigns, OutboxPublisher outbox,
                                      Channel channel, String template, String prefix, int n) {
        // Phone numbers unique per campaign: the dedup rule would (rightly) drop the same text
        // to the same number sent by another test a moment ago.
        long base = ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);
        StringBuilder csv = new StringBuilder("recipientId,email,phone\n");
        for (int i = 1; i <= n; i++) {
            csv.append(prefix).append('-').append(i)
                    .append(',').append(prefix).append(i).append("@example.com")
                    .append(",+601").append(base + i).append('\n');
        }
        return createRunningCampaignFromCsv(campaigns, outbox, channel, template, false, csv.toString());
    }

    public static UUID createRunningCampaignFromCsv(CampaignService campaigns, OutboxPublisher outbox, Channel channel,
                                             String template, boolean transactional, String csv) {
        TenantContext.set(new TenantId(ACME)); // no HTTP request here, so set the tenant ourselves
        try {
            UUID id = campaigns.createCampaign(
                    new CreateCampaignCommand("Delivery test", channel, template, null, transactional),
                    new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))).campaign().getId();
            while (outbox.publishPending() > 0) {
                // drain: CampaignCreated -> fan-out -> PENDING jobs
            }
            return id;
        } finally {
            TenantContext.clear();
        }
    }

    public static long jobs(JdbcTemplate jdbc, UUID campaignId, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM notification_job WHERE campaign_id = ? AND status = ?",
                Long.class, campaignId, status);
    }

    public static long attempts(JdbcTemplate jdbc, UUID campaignId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM delivery_attempt a JOIN notification_job j ON j.id = a.job_id
                WHERE j.campaign_id = ?""", Long.class, campaignId);
    }

    public static long delivered(JdbcTemplate jdbc, UUID campaignId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM provider_message m JOIN notification_job j ON j.id = m.notification_id
                WHERE j.campaign_id = ?""", Long.class, campaignId);
    }

    public static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
