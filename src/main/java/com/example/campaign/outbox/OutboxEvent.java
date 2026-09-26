package com.example.campaign.outbox;

import com.example.campaign.shared.NewAwareEntity;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "outbox_event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent extends NewAwareEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "aggregate_type", nullable = false, length = 64, updatable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private UUID aggregateId;

    @Column(name = "type", nullable = false, length = 64, updatable = false)
    private String type;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    public static OutboxEvent pending(String aggregateType, UUID aggregateId, String type,
                                      String payload, Instant now) {
        OutboxEvent e = new OutboxEvent();
        e.id = UUID.randomUUID();
        e.aggregateType = aggregateType;
        e.aggregateId = aggregateId;
        e.type = type;
        e.payload = payload;
        e.createdAt = now;
        return e;
    }

    public void markPublished(Instant now) {
        if (publishedAt != null) {
            throw new IllegalStateException("Outbox event " + id + " already published");
        }
        this.publishedAt = now;
    }
}
