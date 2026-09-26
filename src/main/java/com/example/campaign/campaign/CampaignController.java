package com.example.campaign.campaign;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.campaign.campaign.CampaignService.CreateCampaignCommand;
import com.example.campaign.campaign.CampaignService.CreateCampaignResult;
import com.example.campaign.campaign.csv.InvalidCsvException;
import com.example.campaign.campaign.csv.RowError;
import com.example.campaign.campaign.CampaignViews.CampaignDetail;
import com.example.campaign.campaign.CampaignViews.CampaignSummary;
import com.example.campaign.shared.PageResponse;

@RestController
@RequestMapping("/campaigns")
public class CampaignController {

    private final CampaignService campaignService;
    private final CampaignQueryService queryService;

    public CampaignController(CampaignService campaignService, CampaignQueryService queryService) {
        this.campaignService = campaignService;
        this.queryService = queryService;
    }

    @GetMapping
    public PageResponse<CampaignSummary> list(
            @RequestParam(required = false) CampaignStatus status,
            @RequestParam(required = false) Channel channel,
            @RequestParam(required = false) String search,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return queryService.list(status, channel, search, pageable);
    }

    @GetMapping("/{id}")
    public CampaignDetail get(@PathVariable UUID id) {
        return queryService.get(id);
    }

    @PostMapping("/{id}/retry-failures")
    public ResponseEntity<CampaignService.RetryFailuresResult> retryFailures(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(campaignService.retryFailures(id));
    }

    public record CreateCampaignResponse(UUID campaignId, CampaignStatus status, int totalRecipients,
                                         int rejectedRows, int duplicateRows, List<RowError> errors) {
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CreateCampaignResponse> create(
            @RequestParam String name,
            @RequestParam Channel channel,
            @RequestParam String template,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime scheduleTime,
            @RequestParam(defaultValue = "false") boolean transactional,
            @RequestPart("file") MultipartFile file) throws IOException {

        if (file.isEmpty()) {
            throw new InvalidCsvException("CSV file is empty");
        }

        CreateCampaignResult result;
        try (InputStream csv = file.getInputStream()) {
            result = campaignService.createCampaign(
                    new CreateCampaignCommand(name, channel, template, scheduleTime, transactional), csv);
        }

        Campaign c = result.campaign();
        return ResponseEntity.accepted()
                .location(URI.create("/campaigns/" + c.getId()))
                .body(new CreateCampaignResponse(c.getId(), c.getStatus(), c.getTotalRecipients(),
                        result.csv().rejected(), result.duplicateRows(), result.csv().errors()));
    }
}
