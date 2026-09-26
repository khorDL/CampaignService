package com.example.campaign.campaign;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CampaignCompletionSweeper {

    private static final Logger log = LoggerFactory.getLogger(CampaignCompletionSweeper.class);
    static final int BATCH_SIZE = 50;

    private final CampaignRepository campaigns;
    private final CampaignCompleter completer;

    public CampaignCompletionSweeper(CampaignRepository campaigns, CampaignCompleter completer) {
        this.campaigns = campaigns;
        this.completer = completer;
    }

    @Scheduled(fixedDelayString = "${app.completion.poll-interval-ms:5000}")
    public void poll() {
        sweep();
    }

    public int sweep() {
        List<UUID> candidates = campaigns.findFinishedRunningIds(BATCH_SIZE);
        int finished = 0;
        for (UUID id : candidates) {
            try {
                if (completer.tryFinish(id)) {
                    finished++;
                }
            } catch (RuntimeException e) {
                log.warn("Finishing campaign failed, will retry campaignId={}", id, e);
            }
        }
        return finished;
    }
}
