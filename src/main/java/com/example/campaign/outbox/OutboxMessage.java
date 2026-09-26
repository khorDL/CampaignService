package com.example.campaign.outbox;

import java.util.UUID;

public record OutboxMessage(UUID eventId, String type, String aggregateType, UUID aggregateId, String payload) {

    static OutboxMessage from(OutboxEvent e) {
        return new OutboxMessage(e.getId(), e.getType(), e.getAggregateType(), e.getAggregateId(), e.getPayload());
    }
}
