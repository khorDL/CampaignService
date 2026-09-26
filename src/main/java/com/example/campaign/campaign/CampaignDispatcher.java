package com.example.campaign.campaign;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.example.campaign.shared.LogContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.campaign.delivery.JobFanOut;

@Service
public class CampaignDispatcher {

    private static final Logger log = LoggerFactory.getLogger(CampaignDispatcher.class);

    private final CampaignRepository campaignRepository;
    private final JobFanOut fanOut;
    private final Clock clock;

    public CampaignDispatcher(CampaignRepository campaignRepository, JobFanOut fanOut, Clock clock) {
        this.campaignRepository = campaignRepository;
        this.fanOut = fanOut;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean dispatch(UUID campaignId) {
        Instant now = clock.instant();
        Optional<Campaign> locked = campaignRepository.tryLock(campaignId);
        if (locked.isEmpty()) {
            return false; // unknown id, or another dispatcher holds the lock right now
        }
        Campaign campaign = locked.get();
        if (campaign.getStatus() != CampaignStatus.SCHEDULED || !campaign.isDue(now)) {
            return false; // already started, or scheduled for later (the poller will come back)
        }

        // Background thread: reuse the upload's correlationId so these logs join up with it.
        try (var ignored = LogContext.with("tenantId", campaign.getTenantId(), "campaignId", campaign.getId(),
                "correlationId", campaign.getCorrelationId())) {
            JobFanOut.Result result = fanOut.createJobs(campaign.getId(), campaign.getTenantId(),
                    campaign.getChannel(), now);
            campaign.markRunning();
            log.info("Campaign dispatched campaignId={} status={} jobsCreated={} pending={} skipped={}",
                    campaign.getId(), campaign.getStatus(), result.inserted(), result.pending(), result.skipped());
            return true;
        }
    }
}
