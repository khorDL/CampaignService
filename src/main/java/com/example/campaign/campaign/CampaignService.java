package com.example.campaign.campaign;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.campaign.campaign.csv.CsvParseResult;
import com.example.campaign.campaign.csv.CsvRecipientParser;
import com.example.campaign.campaign.csv.InvalidCsvException;
import com.example.campaign.campaign.csv.RecipientBatchWriter;
import com.example.campaign.delivery.JobStats;
import com.example.campaign.outbox.OutboxEvent;
import com.example.campaign.outbox.OutboxEventRepository;
import com.example.campaign.shared.CorrelationIdFilter;
import com.example.campaign.shared.TenantContext;
import com.example.campaign.shared.TenantId;

@Service
public class CampaignService {

    private static final Logger log = LoggerFactory.getLogger(CampaignService.class);
    static final int CSV_BATCH_SIZE = 1000;

    private final CampaignRepository campaignRepository;
    private final TenantRepository tenantRepository;
    private final OutboxEventRepository outboxRepository;
    private final RecipientBatchWriter recipientWriter;
    private final JobStats jobStats;
    private final Clock clock;
    private final CsvRecipientParser parser = new CsvRecipientParser(CSV_BATCH_SIZE);

    public CampaignService(CampaignRepository campaignRepository, TenantRepository tenantRepository,
                           OutboxEventRepository outboxRepository, RecipientBatchWriter recipientWriter,
                           JobStats jobStats, Clock clock) {
        this.campaignRepository = campaignRepository;
        this.tenantRepository = tenantRepository;
        this.outboxRepository = outboxRepository;
        this.recipientWriter = recipientWriter;
        this.jobStats = jobStats;
        this.clock = clock;
    }

    public record RetryFailuresResult(UUID campaignId, CampaignStatus status, int requeued) {
    }

    @Transactional
    public RetryFailuresResult retryFailures(UUID campaignId) {
        TenantId tenantId = TenantContext.require();
        // Blocking lock: the completion sweeper can't finish the campaign halfway through this.
        Campaign campaign = campaignRepository.lockForUpdate(campaignId, tenantId.value())
                .orElseThrow(() -> new CampaignNotFoundException(campaignId));

        campaign.checkCanRetry(); // 409 if it never started
        Instant now = clock.instant();
        int requeued = jobStats.requeueFailed(campaignId, tenantId.value(), now);
        campaign.reopenForRetry(requeued);

        if (requeued > 0) {
            outboxRepository.save(OutboxEvent.pending(CampaignEvents.AGGREGATE_TYPE, campaignId,
                    CampaignEvents.CAMPAIGN_RETRY_REQUESTED,
                    "{\"campaignId\":\"" + campaignId + "\",\"tenantId\":\"" + tenantId.value()
                            + "\",\"requeued\":" + requeued + "}", now));
        }
        log.info("Retry failures requested campaignId={} requeued={} status={}",
                campaignId, requeued, campaign.getStatus());
        return new RetryFailuresResult(campaignId, campaign.getStatus(), requeued);
    }

    public record CreateCampaignCommand(String name, Channel channel, String template,
                                        OffsetDateTime scheduleTime, boolean transactional) {
    }

    public record CreateCampaignResult(Campaign campaign, int duplicateRows, CsvParseResult csv) {
    }

    @Transactional
    public CreateCampaignResult createCampaign(CreateCampaignCommand cmd, InputStream csv) {
        Instant now = clock.instant();
        TenantId tenantId = TenantContext.require();

        // Row lock serialises concurrent uploads per tenant.
        Tenant tenant = tenantRepository.findByIdForUpdate(tenantId.value())
                .orElseThrow(() -> new IllegalStateException("Tenant vanished: " + tenantId.value()));
        tenant.checkCanCreateCampaign(campaignRepository.countByTenantId(tenant.getId()));

        // Flush now: recipients reference it by foreign key.
        Campaign campaign = Campaign.create(tenantId, cmd.name(), cmd.channel(), cmd.template(),
                cmd.scheduleTime(), cmd.transactional(), now);
        campaign.traceWith(MDC.get(CorrelationIdFilter.MDC_KEY));
        campaignRepository.saveAndFlush(campaign);

        AtomicInteger inserted = new AtomicInteger();
        CsvParseResult result;
        try {
            result = parser.parse(csv, cmd.channel(), batch ->
                    inserted.addAndGet(recipientWriter.insert(campaign.getId(), tenant.getId(), batch)));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read CSV upload", e);
        }
        if (inserted.get() == 0) {
            throw new InvalidCsvException("CSV contains no valid recipients", result.errors());
        }

        // Throwing here also rolls back the campaign and its recipients.
        tenant.reserveMessages(inserted.get());
        campaign.recordRecipients(inserted.get());

        outboxRepository.save(OutboxEvent.pending(CampaignEvents.AGGREGATE_TYPE, campaign.getId(), CampaignEvents.CAMPAIGN_CREATED,
                campaignCreatedPayload(campaign), now));

        int duplicates = result.accepted() - inserted.get();
        log.info("Campaign created campaignId={} channel={} recipients={} rejectedRows={} duplicateRows={} scheduled={}",
                campaign.getId(), campaign.getChannel(), inserted.get(), result.rejected(), duplicates,
                campaign.getScheduleTime() != null);
        return new CreateCampaignResult(campaign, duplicates, result);
    }

    private static String campaignCreatedPayload(Campaign c) {
        // Only ids: consumers load fresh state themselves. No PII in events.
        return "{\"campaignId\":\"" + c.getId() + "\",\"tenantId\":\"" + c.getTenantId()
                + "\",\"channel\":\"" + c.getChannel() + "\"}";
    }
}
