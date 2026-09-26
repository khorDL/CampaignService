package com.example.campaign.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.campaign.campaign.Channel;
import com.example.campaign.rules.ContentHasher;

@Component
public class JobClaimer {

    private final NotificationJobRepository jobs;
    private final NamedParameterJdbcTemplate jdbc;

    public JobClaimer(NotificationJobRepository jobs, NamedParameterJdbcTemplate jdbc) {
        this.jobs = jobs;
        this.jdbc = jdbc;
    }

    public record ClaimedJob(UUID jobId, UUID tenantId, UUID campaignId, Channel channel,
                             String idempotencyKey, int retryCount, String to, String message,
                             String recipientRef, String phone, String timezone, boolean transactional,
                             String contentHash, String correlationId) {
    }

    private record Context(String to, String message, String recipientRef, String phone, String timezone,
                           boolean transactional, String correlationId) {
    }

    @Transactional
    public List<ClaimedJob> claim(Channel channel, int limit, Instant now, Duration lease) {
        if (limit <= 0) {
            return List.of();
        }
        List<NotificationJob> locked = jobs.lockDue(channel.name(), now, limit);
        if (locked.isEmpty()) {
            return List.of();
        }
        for (NotificationJob job : locked) {
            job.startProcessing(now, lease);
        }

        Map<UUID, Context> contexts = loadContexts(locked.stream().map(NotificationJob::getId).toList(), channel);
        return locked.stream().map(j -> {
            Context c = contexts.get(j.getId());
            // Stored on the job (commits with the claim) so the dedup rule can find it later.
            String hash = ContentHasher.hash(j.getTenantId(), j.getChannel(), c.to(), c.message());
            j.assignContentHash(hash);
            return new ClaimedJob(j.getId(), j.getTenantId(), j.getCampaignId(), j.getChannel(),
                    j.getIdempotencyKey(), j.getRetryCount(), c.to(), c.message(),
                    c.recipientRef(), c.phone(), c.timezone(), c.transactional(), hash, c.correlationId());
        }).toList();
    }

    private Map<UUID, Context> loadContexts(List<UUID> jobIds, Channel channel) {
        Map<UUID, Context> result = new HashMap<>();
        jdbc.query("""
                SELECT j.id, r.recipient_ref, r.email, r.phone, r.timezone, c.template, c.transactional, c.correlation_id
                FROM notification_job j
                JOIN recipient r ON r.id = j.recipient_id
                JOIN campaign  c ON c.id = j.campaign_id
                WHERE j.id IN (:ids)
                """, new MapSqlParameterSource("ids", jobIds), rs -> {
            String email = rs.getString("email");
            String phone = rs.getString("phone");
            // PUSH has no device-token column in the CSV format, so the phone number stands in for it.
            String to = channel == Channel.EMAIL ? email : phone;
            String message = TemplateRenderer.render(rs.getString("template"),
                    rs.getString("recipient_ref"), email, phone);
            result.put(rs.getObject("id", UUID.class), new Context(to, message, rs.getString("recipient_ref"),
                    phone, rs.getString("timezone"), rs.getBoolean("transactional"), rs.getString("correlation_id")));
        });
        return result;
    }
}
