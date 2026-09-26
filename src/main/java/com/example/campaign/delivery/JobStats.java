package com.example.campaign.delivery;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class JobStats {

    private final JdbcTemplate jdbc;

    public JobStats(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Counts(long active, long sent, long failed, long skipped) {
    }

    public Counts count(UUID campaignId) {
        return jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE status IN ('PENDING', 'PROCESSING')) AS active,
                       count(*) FILTER (WHERE status = 'SENT')    AS sent,
                       count(*) FILTER (WHERE status = 'FAILED')  AS failed,
                       count(*) FILTER (WHERE status = 'SKIPPED') AS skipped
                FROM notification_job WHERE campaign_id = ?
                """, (rs, i) -> new Counts(rs.getLong("active"), rs.getLong("sent"),
                rs.getLong("failed"), rs.getLong("skipped")), campaignId);
    }

    public int requeueFailed(UUID campaignId, UUID tenantId, Instant now) {
        Timestamp ts = Timestamp.from(now);
        return jdbc.update("""
                UPDATE notification_job
                SET status = 'PENDING', retry_count = 0, next_attempt_at = ?, locked_until = NULL, updated_at = ?
                WHERE campaign_id = ? AND tenant_id = ? AND status = 'FAILED'
                """, ts, ts, campaignId, tenantId);
    }
}
