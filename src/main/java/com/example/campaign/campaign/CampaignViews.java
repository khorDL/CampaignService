package com.example.campaign.campaign;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.campaign.delivery.JobStatus;

public final class CampaignViews {

    private CampaignViews() {
    }

    public record CampaignSummary(UUID campaignId, UUID tenantId, String name, Channel channel,
                                  CampaignStatus status, int totalRecipients, long sentCount,
                                  long failedCount, OffsetDateTime createdAt) {
    }

    public record CampaignDetail(UUID campaignId, UUID tenantId, String name, Channel channel,
                                 CampaignStatus status, String template, OffsetDateTime scheduleTime,
                                 boolean transactional, int totalRecipients, OffsetDateTime createdAt,
                                 CampaignStats stats) {
    }

    public record CampaignStats(Map<JobStatus, Long> jobsByStatus, Double deliveryRate, double progress,
                                long retryQueueSize, long throughputPerMinute,
                                List<ErrorCount> errorBreakdown, List<TimelinePoint> timeline) {
    }

    public record ErrorCount(JobStatus status, String reason, long count) {
    }

    public record TimelinePoint(Instant minute, long sent, long failed) {
    }
}
