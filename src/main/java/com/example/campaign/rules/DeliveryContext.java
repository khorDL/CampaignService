package com.example.campaign.rules;

import java.time.Instant;
import java.util.UUID;

import com.example.campaign.campaign.Channel;

public record DeliveryContext(UUID tenantId, UUID campaignId, UUID jobId, String recipientRef,
                              Channel channel, String to, String phone, String timezone,
                              String message, String contentHash, boolean transactional, Instant now) {
}
