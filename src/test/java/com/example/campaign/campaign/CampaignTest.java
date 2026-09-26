package com.example.campaign.campaign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.campaign.shared.TenantId;

class CampaignTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private Campaign campaign;

    @BeforeEach
    void setUp() {
        campaign = Campaign.create(new TenantId(UUID.randomUUID()), "Promo", Channel.SMS, "Hi", null, false, NOW);
    }

    @Test
    void finish_withSomethingSent_isCompleted_evenWithSomeFailures() {
        campaign.markRunning();
        campaign.finish(8, 2);
        assertEquals(CampaignStatus.COMPLETED, campaign.getStatus());
    }

    @Test
    void finish_withNothingSentAndFailures_isFailed() {
        campaign.markRunning();
        campaign.finish(0, 5);
        assertEquals(CampaignStatus.FAILED, campaign.getStatus());
    }

    @Test
    void finish_withEveryoneSkipped_isCompleted() {
        campaign.markRunning();
        campaign.finish(0, 0); // all recipients unsubscribed: nothing went wrong
        assertEquals(CampaignStatus.COMPLETED, campaign.getStatus());
    }

    @Test
    void finish_beforeRunning_throws() {
        assertThrows(IllegalStateException.class, () -> campaign.finish(1, 0));
    }

    @Test
    void retry_onFinishedCampaign_withRequeuedJobs_reopensIt() {
        campaign.markRunning();
        campaign.finish(0, 3);

        campaign.reopenForRetry(3);

        assertEquals(CampaignStatus.RUNNING, campaign.getStatus());
    }

    @Test
    void retry_withNothingRequeued_changesNothing() {
        campaign.markRunning();
        campaign.finish(5, 0);

        campaign.reopenForRetry(0);

        assertEquals(CampaignStatus.COMPLETED, campaign.getStatus());
    }

    @Test
    void retry_beforeStart_isAConflict() {
        assertThrows(IllegalCampaignStateException.class, () -> campaign.reopenForRetry(0));
    }
}
