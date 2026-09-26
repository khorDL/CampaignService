package com.example.campaign.provider;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.example.campaign.campaign.Channel;

@Component
public class ProviderMessageStore {

    private final JdbcTemplate jdbc;

    public ProviderMessageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Stored(UUID providerMessageId, boolean duplicate) {
    }

    public Optional<UUID> findByKey(String idempotencyKey) {
        List<UUID> ids = jdbc.queryForList(
                "SELECT id FROM provider_message WHERE idempotency_key = ?", UUID.class, idempotencyKey);
        return ids.stream().findFirst();
    }

    public Stored saveOnce(Channel channel, String idempotencyKey, UUID tenantId, UUID notificationId,
                           String to, String body, Instant now) {
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
                INSERT INTO provider_message (id, channel, idempotency_key, tenant_id, notification_id,
                                              to_address, body, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (idempotency_key) DO NOTHING
                """, id, channel.name(), idempotencyKey, tenantId, notificationId, to, body, Timestamp.from(now));
        if (inserted == 1) {
            return new Stored(id, false);
        }
        UUID existing = findByKey(idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Conflict on key but no row found"));
        return new Stored(existing, true);
    }
}
