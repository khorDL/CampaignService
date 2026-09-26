package com.example.campaign.delivery;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.example.campaign.campaign.Channel;

@Component
public class JobFanOut {

    public static final String SUPPRESSED_REASON = "Recipient unsubscribed";

    // Key format must match NotificationJob.buildIdempotencyKey (tenant:campaign:recipient:channel).
    private static final String FAN_OUT_SQL = """
            INSERT INTO notification_job (id, tenant_id, campaign_id, recipient_id, channel, status,
                                          retry_count, next_attempt_at, idempotency_key, last_error,
                                          created_at, updated_at)
            SELECT gen_random_uuid(), r.tenant_id, r.campaign_id, r.id, :channel,
                   CASE WHEN s.id IS NULL THEN 'PENDING' ELSE 'SKIPPED' END,
                   0,
                   CASE WHEN s.id IS NULL THEN CAST(:now AS timestamptz) END, -- explicit type: inside CASE, Postgres would guess "text"
                   r.tenant_id::text || ':' || r.campaign_id::text || ':' || r.id::text || ':' || :channel,
                   CASE WHEN s.id IS NULL THEN NULL ELSE CAST(:suppressedReason AS varchar) END,
                   CAST(:now AS timestamptz), CAST(:now AS timestamptz)
            FROM recipient r
            LEFT JOIN suppression_entry s
                   ON s.tenant_id = r.tenant_id
                  AND s.recipient_ref = r.recipient_ref
                  AND s.channel = :channel
            WHERE r.campaign_id = :campaignId
              AND r.tenant_id = :tenantId
            ON CONFLICT (idempotency_key) DO NOTHING
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JobFanOut(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Result(int inserted, long pending, long skipped) {
    }

    public Result createJobs(UUID campaignId, UUID tenantId, Channel channel, Instant now) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("campaignId", campaignId)
                .addValue("tenantId", tenantId)
                .addValue("channel", channel.name())
                .addValue("suppressedReason", SUPPRESSED_REASON)
                .addValue("now", Timestamp.from(now));

        int inserted = jdbc.update(FAN_OUT_SQL, p);

        long[] counts = new long[2];
        jdbc.query("""
                SELECT status, count(*) AS n FROM notification_job
                WHERE campaign_id = :campaignId AND tenant_id = :tenantId AND status IN ('PENDING', 'SKIPPED')
                GROUP BY status
                """, p, rs -> {
            counts["PENDING".equals(rs.getString("status")) ? 0 : 1] = rs.getLong("n");
        });
        return new Result(inserted, counts[0], counts[1]);
    }
}
