package com.example.campaign.campaign;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.example.campaign.outbox.OutboxMessage;

@Component
public class CampaignEventListener {

    private final CampaignDispatcher dispatcher;

    public CampaignEventListener(CampaignDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @EventListener
    public void on(OutboxMessage message) {
        if (CampaignEvents.CAMPAIGN_CREATED.equals(message.type())) {
            dispatcher.dispatch(message.aggregateId());
        }
    }
}
