package com.example.campaign.campaign;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.campaign.campaign.CampaignRepository.Filters;
import com.example.campaign.campaign.CampaignViews.CampaignDetail;
import com.example.campaign.campaign.CampaignViews.CampaignStats;
import com.example.campaign.campaign.CampaignViews.CampaignSummary;
import com.example.campaign.campaign.CampaignViews.ErrorCount;
import com.example.campaign.campaign.CampaignViews.TimelinePoint;
import com.example.campaign.delivery.JobStatus;
import com.example.campaign.shared.PageResponse;
import com.example.campaign.shared.TenantContext;

@Service
@Transactional(readOnly = true)
public class CampaignQueryService {

    private static final int TIMELINE_MINUTES = 60;
    private static final int MAX_ERROR_ROWS = 20;

    private final CampaignRepository campaignRepository;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public CampaignQueryService(CampaignRepository campaignRepository, NamedParameterJdbcTemplate jdbc,
                                Clock clock) {
        this.campaignRepository = campaignRepository;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public PageResponse<CampaignSummary> list(CampaignStatus status, Channel channel, String search,
                                              Pageable pageable) {
        UUID tenantId = TenantContext.require().value();

        // Unused filters are null; Spring Data JPA 4 rejects nulls in allOf(), so drop them first.
        List<Specification<Campaign>> filters = Stream.of(
                        Filters.tenant(tenantId), Filters.status(status), Filters.channel(channel), Filters.search(search))
                .filter(Objects::nonNull)
                .toList();
        Specification<Campaign> spec = Specification.allOf(filters);
        Page<Campaign> page = campaignRepository.findAll(spec, pageable);

        // One GROUP BY for the whole page instead of one query per row (no N+1).
        Map<UUID, Map<JobStatus, Long>> counts =
                countJobsByStatus(tenantId, page.getContent().stream().map(Campaign::getId).toList());

        return PageResponse.of(page, c -> {
            Map<JobStatus, Long> byStatus = counts.getOrDefault(c.getId(), Map.of());
            return new CampaignSummary(c.getId(), c.getTenantId(), c.getName(), c.getChannel(), c.getStatus(),
                    c.getTotalRecipients(),
                    byStatus.getOrDefault(JobStatus.SENT, 0L),
                    byStatus.getOrDefault(JobStatus.FAILED, 0L),
                    c.getCreatedAt());
        });
    }

    private Map<UUID, Map<JobStatus, Long>> countJobsByStatus(UUID tenantId, Collection<UUID> campaignIds) {
        Map<UUID, Map<JobStatus, Long>> result = new HashMap<>();
        if (campaignIds.isEmpty()) {
            return result;
        }
        jdbc.query("""
                SELECT campaign_id, status, count(*) AS n
                FROM notification_job
                WHERE tenant_id = :tenantId AND campaign_id IN (:ids)
                GROUP BY campaign_id, status
                """,
                new MapSqlParameterSource("tenantId", tenantId).addValue("ids", campaignIds),
                rs -> {
                    result.computeIfAbsent(rs.getObject("campaign_id", UUID.class), k -> new EnumMap<>(JobStatus.class))
                            .put(JobStatus.valueOf(rs.getString("status")), rs.getLong("n"));
                });
        return result;
    }

    public CampaignDetail get(UUID campaignId) {
        UUID tenantId = TenantContext.require().value();
        Campaign c = campaignRepository.findByIdAndTenantId(campaignId, tenantId)
                .orElseThrow(() -> new CampaignNotFoundException(campaignId));

        return new CampaignDetail(c.getId(), c.getTenantId(), c.getName(), c.getChannel(), c.getStatus(),
                c.getTemplate(), c.getScheduleTime(), c.isTransactional(), c.getTotalRecipients(),
                c.getCreatedAt(), stats(c, tenantId));
    }

    private CampaignStats stats(Campaign c, UUID tenantId) {
        Instant now = clock.instant();
        MapSqlParameterSource p = new MapSqlParameterSource("campaignId", c.getId())
                .addValue("tenantId", tenantId);

        Map<JobStatus, Long> byStatus = new EnumMap<>(JobStatus.class);
        for (JobStatus s : JobStatus.values()) {
            byStatus.put(s, 0L);
        }
        jdbc.query("""
                SELECT status, count(*) AS n FROM notification_job
                WHERE campaign_id = :campaignId AND tenant_id = :tenantId
                GROUP BY status
                """, p, rs -> {
            byStatus.put(JobStatus.valueOf(rs.getString("status")), rs.getLong("n"));
        });

        long sent = byStatus.get(JobStatus.SENT);
        long failed = byStatus.get(JobStatus.FAILED);
        long skipped = byStatus.get(JobStatus.SKIPPED);
        Double deliveryRate = (sent + failed) == 0 ? null : (double) sent / (sent + failed);
        double progress = c.getTotalRecipients() == 0 ? 0
                : Math.min(1.0, (double) (sent + failed + skipped) / c.getTotalRecipients());

        Long retryQueue = jdbc.queryForObject("""
                SELECT count(*) FROM notification_job
                WHERE campaign_id = :campaignId AND tenant_id = :tenantId
                  AND status = 'PENDING' AND retry_count > 0
                """, p, Long.class);

        List<ErrorCount> errors = jdbc.query("""
                SELECT status, last_error, count(*) AS n FROM notification_job
                WHERE campaign_id = :campaignId AND tenant_id = :tenantId AND last_error IS NOT NULL
                GROUP BY status, last_error
                ORDER BY n DESC
                LIMIT :limit
                """, new MapSqlParameterSource(p.getValues()).addValue("limit", MAX_ERROR_ROWS),
                (rs, i) -> new ErrorCount(JobStatus.valueOf(rs.getString("status")),
                        rs.getString("last_error"), rs.getLong("n")));

        MapSqlParameterSource since = new MapSqlParameterSource(p.getValues())
                .addValue("since", Timestamp.from(now.minus(Duration.ofMinutes(TIMELINE_MINUTES))))
                .addValue("lastMinute", Timestamp.from(now.minus(Duration.ofMinutes(1))));

        List<TimelinePoint> timeline = jdbc.query("""
                SELECT date_trunc('minute', a.created_at) AS minute,
                       count(*) FILTER (WHERE a.provider_status = 'SENT')  AS sent,
                       count(*) FILTER (WHERE a.provider_status <> 'SENT') AS failed
                FROM delivery_attempt a
                JOIN notification_job j ON j.id = a.job_id
                WHERE j.campaign_id = :campaignId AND j.tenant_id = :tenantId AND a.created_at >= :since
                GROUP BY 1
                ORDER BY 1
                """, since, (rs, i) -> new TimelinePoint(rs.getTimestamp("minute").toInstant(),
                rs.getLong("sent"), rs.getLong("failed")));

        Long throughput = jdbc.queryForObject("""
                SELECT count(*) FROM delivery_attempt a
                JOIN notification_job j ON j.id = a.job_id
                WHERE j.campaign_id = :campaignId AND j.tenant_id = :tenantId
                  AND a.provider_status = 'SENT' AND a.created_at >= :lastMinute
                """, since, Long.class);

        return new CampaignStats(byStatus, deliveryRate, progress,
                retryQueue == null ? 0 : retryQueue, throughput == null ? 0 : throughput, errors, timeline);
    }
}
