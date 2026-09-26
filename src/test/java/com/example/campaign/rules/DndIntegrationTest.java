package com.example.campaign.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import com.example.campaign.TestcontainersConfiguration;
import com.example.campaign.campaign.CampaignService;
import com.example.campaign.campaign.Channel;
import com.example.campaign.delivery.DeliveryTestSupport;
import com.example.campaign.delivery.DeliveryWorker;
import com.example.campaign.outbox.OutboxPublisher;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, DndIntegrationTest.FixedClock.class})
@TestPropertySource(properties = {"app.rules.dnd-start=22:00", "app.rules.dnd-end=08:00"})
class DndIntegrationTest {

    static final Instant ELEVEN_PM_KL = Instant.parse("2026-01-15T15:00:00Z");
    static final Instant EIGHT_AM_KL_NEXT_DAY = Instant.parse("2026-01-16T00:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary // wins over ClockConfig's system clock
        Clock fixedClock() {
            return Clock.fixed(ELEVEN_PM_KL, ZoneOffset.UTC);
        }
    }

    @Autowired CampaignService campaigns;
    @Autowired OutboxPublisher outbox;
    @Autowired DeliveryWorker worker;
    @Autowired JdbcTemplate jdbc;

    @Test
    void marketingSms_at11pm_waitsUntil8am_withReason() {
        UUID id = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Promo", false, csv("+601"));

        worker.runOnce();

        assertEquals(2, jobs(id, "PENDING"));
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(*) FROM notification_job WHERE campaign_id = ? AND retry_count = 0
                  AND next_attempt_at = ? AND last_error LIKE 'Outside social hours%'""",
                Long.class, id, java.sql.Timestamp.from(EIGHT_AM_KL_NEXT_DAY)));
        assertEquals(0, attempts(id)); // provider never called
    }

    @Test
    void transactionalSms_at11pm_isSentImmediately() { // e.g. an OTP
        UUID id = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Your OTP is 123456", true, csv("+601"));

        worker.runOnce();

        assertEquals(2, jobs(id, "SENT"));
    }

    @Test
    void email_at11pm_isSent() {
        UUID id = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.EMAIL, "Newsletter", false, csv("+601"));

        worker.runOnce();

        assertEquals(2, jobs(id, "SENT"));
    }

    @Test
    void londonRecipient_at3pmLondonTime_isSent() {
        UUID id = DeliveryTestSupport.createRunningCampaignFromCsv(campaigns, outbox, Channel.SMS, "Promo UK", false, csv("+447"));

        worker.runOnce();

        assertEquals(2, jobs(id, "SENT"));
    }

    private static String csv(String phonePrefix) {
        String prefix = UUID.randomUUID().toString().substring(0, 6);
        long base = ThreadLocalRandom.current().nextLong(100_000_000L, 900_000_000L);
        return "recipientId,email,phone\n"
                + prefix + "-1," + prefix + "1@example.com," + phonePrefix + (base + 1) + "\n"
                + prefix + "-2," + prefix + "2@example.com," + phonePrefix + (base + 2) + "\n";
    }

    private long jobs(UUID campaignId, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM notification_job WHERE campaign_id = ? AND status = ?",
                Long.class, campaignId, status);
    }

    private long attempts(UUID campaignId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM delivery_attempt a JOIN notification_job j ON j.id = a.job_id
                WHERE j.campaign_id = ?""", Long.class, campaignId);
    }
}
