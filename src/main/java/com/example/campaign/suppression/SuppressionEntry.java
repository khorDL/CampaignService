package com.example.campaign.suppression;

import java.util.UUID;

import com.example.campaign.campaign.Channel;
import com.example.campaign.shared.NewAwareEntity;
import com.example.campaign.shared.TenantId;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "suppression_entry")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SuppressionEntry extends NewAwareEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "recipient_ref", nullable = false, length = 255, updatable = false)
    private String recipientRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16, updatable = false)
    private Channel channel;

    public static SuppressionEntry of(TenantId tenantId, String recipientRef, Channel channel) {
        if (recipientRef == null || recipientRef.isBlank() || recipientRef.length() > 255) {
            throw new IllegalArgumentException("recipientId is required (max 255 chars)");
        }
        if (channel == null) {
            throw new IllegalArgumentException("channel is required");
        }
        SuppressionEntry e = new SuppressionEntry();
        e.id = UUID.randomUUID();
        e.tenantId = tenantId.value();
        e.recipientRef = recipientRef.trim();
        e.channel = channel;
        return e;
    }
}
