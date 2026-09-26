package com.example.campaign.campaign;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "tenant")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Tenant {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "max_campaigns", nullable = false)
    private int maxCampaigns;

    @Column(name = "max_messages", nullable = false)
    private long maxMessages;

    @Column(name = "used_messages", nullable = false)
    private long usedMessages;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public void checkCanCreateCampaign(long existingCampaigns) {
        if (existingCampaigns >= maxCampaigns) {
            throw new CreditLimitExceededException(
                    "Tenant has reached its campaign limit (" + maxCampaigns + ")");
        }
    }

    public void reserveMessages(long count) {
        if (usedMessages + count > maxMessages) {
            throw new CreditLimitExceededException(
                    "Tenant has exceeded monthly billing limit (" + (maxMessages - usedMessages)
                            + " messages left, " + count + " requested)");
        }
        this.usedMessages += count;
    }
}
