package com.example.campaign.campaign;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DueCampaignPoller {

    private static final Logger log = LoggerFactory.getLogger(DueCampaignPoller.class);
    static final int BATCH_SIZE = 20;

    private final CampaignRepository campaignRepository;
    private final CampaignDispatcher dispatcher;
    private final Clock clock;

    public DueCampaignPoller(CampaignRepository campaignRepository, CampaignDispatcher dispatcher, Clock clock) {
        this.campaignRepository = campaignRepository;
        this.dispatcher = dispatcher;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.poll-interval-ms:5000}")
    public void poll() {
        dispatchDue();
    }

    public int dispatchDue() {
        List<UUID> due = campaignRepository.findDueIds(CampaignStatus.SCHEDULED,
                OffsetDateTime.now(clock), PageRequest.of(0, BATCH_SIZE));
        int started = 0;
        for (UUID id : due) {
            try {
                if (dispatcher.dispatch(id)) {
                    started++;
                }
            } catch (RuntimeException e) {
                // One bad campaign must not stop the others; it is retried next poll.
                log.warn("Dispatch failed, will retry campaignId={}", id, e);
            }
        }
        return started;
    }
}
