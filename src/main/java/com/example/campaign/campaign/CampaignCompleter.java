package com.example.campaign.campaign;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.campaign.delivery.JobStats;
import com.example.campaign.outbox.OutboxEvent;
import com.example.campaign.outbox.OutboxEventRepository;
import com.example.campaign.shared.LogContext;

@Service
public class CampaignCompleter {

    private static final Logger log = LoggerFactory.getLogger(CampaignCompleter.class);

    private final CampaignRepository campaigns;
    private final JobStats jobStats;
    private final OutboxEventRepository outbox;
    private final Clock clock;

    public CampaignCompleter(CampaignRepository campaigns, JobStats jobStats, OutboxEventRepository outbox,
                             Clock clock) {
        this.campaigns = campaigns;
        this.jobStats = jobStats;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryFinish(UUID campaignId) {
        Optional<Campaign> locked = campaigns.tryLock(campaignId);
        if (locked.isEmpty() || locked.get().getStatus() != CampaignStatus.RUNNING) {
            return false;
        }
        Campaign campaign = locked.get();

        // Re-check under the lock: retry-failures may have requeued jobs since we looked.
        JobStats.Counts counts = jobStats.count(campaignId);
        if (counts.active() > 0) {
            return false;
        }

        campaign.finish(counts.sent(), counts.failed());
        Instant now = clock.instant();
        outbox.save(OutboxEvent.pending(CampaignEvents.AGGREGATE_TYPE, campaign.getId(),
                CampaignEvents.CAMPAIGN_FINISHED,
                "{\"campaignId\":\"" + campaign.getId() + "\",\"tenantId\":\"" + campaign.getTenantId()
                        + "\",\"status\":\"" + campaign.getStatus() + "\",\"sent\":" + counts.sent()
                        + ",\"failed\":" + counts.failed() + ",\"skipped\":" + counts.skipped() + "}",
                now));
        try (var ignored = LogContext.with("tenantId", campaign.getTenantId(), "campaignId", campaign.getId(),
                "correlationId", campaign.getCorrelationId(), "status", campaign.getStatus())) {
            log.info("Campaign finished tenantId={} campaignId={} status={} sent={} failed={} skipped={}",
                    campaign.getTenantId(), campaign.getId(), campaign.getStatus(),
                    counts.sent(), counts.failed(), counts.skipped());
        }
        return true;
    }
}
