package com.example.campaign.campaign;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import com.example.campaign.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CampaignQueryIntegrationTest {

    private static final String ACME = "11111111-1111-1111-1111-111111111111";
    private static final String GLOBEX = "22222222-2222-2222-2222-222222222222";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private UUID campaignId;
    private String uniqueName;

    @BeforeEach
    void createCampaignWithJobs() throws Exception {
        uniqueName = "Query test " + UUID.randomUUID();
        String csv = """
                recipientId,email,phone
                q1,,+60111111111
                q2,,+60122222222
                q3,,+60133333333
                q4,,+60144444444
                q5,,+60155555555
                """;
        String body = mvc.perform(multipart("/campaigns")
                        .file(new MockMultipartFile("file", "r.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                        .param("name", uniqueName).param("channel", "SMS").param("template", "Hi")
                        .header("X-Tenant-Id", ACME))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        campaignId = UUID.fromString(JsonPath.read(body, "$.campaignId"));

        List<UUID> recipients = jdbc.queryForList(
                "SELECT id FROM recipient WHERE campaign_id = ? ORDER BY recipient_ref", UUID.class, campaignId);
        insertJob(recipients.get(0), "SENT", 0, null, "SENT");
        insertJob(recipients.get(1), "SENT", 0, null, "SENT");
        insertJob(recipients.get(2), "FAILED", 3, "HTTP_503", "HTTP_503");
        insertJob(recipients.get(3), "PENDING", 1, "TIMEOUT", "TIMEOUT");
        insertJob(recipients.get(4), "SKIPPED", 0, "Recipient unsubscribed", null);
    }

    @Test
    void detail_showsOperationalMetrics() throws Exception {
        mvc.perform(get("/campaigns/{id}", campaignId).header("X-Tenant-Id", ACME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(uniqueName))
                .andExpect(jsonPath("$.totalRecipients").value(5))
                .andExpect(jsonPath("$.stats.jobsByStatus.SENT").value(2))
                .andExpect(jsonPath("$.stats.jobsByStatus.FAILED").value(1))
                .andExpect(jsonPath("$.stats.jobsByStatus.PENDING").value(1))
                .andExpect(jsonPath("$.stats.jobsByStatus.SKIPPED").value(1))
                .andExpect(jsonPath("$.stats.jobsByStatus.PROCESSING").value(0))
                .andExpect(jsonPath("$.stats.deliveryRate").value(2.0 / 3))   // 2 sent / (2 sent + 1 failed)
                .andExpect(jsonPath("$.stats.progress").value(0.8))            // 4 of 5 finished
                .andExpect(jsonPath("$.stats.retryQueueSize").value(1))
                .andExpect(jsonPath("$.stats.throughputPerMinute").value(2))
                .andExpect(jsonPath("$.stats.errorBreakdown[*].reason", hasItem("HTTP_503")))
                .andExpect(jsonPath("$.stats.errorBreakdown[*].reason", hasItem("Recipient unsubscribed")))
                .andExpect(jsonPath("$.stats.timeline[0].sent").value(2))
                .andExpect(jsonPath("$.stats.timeline[0].failed").value(2));
    }

    @Test
    void otherTenant_gets404_notTheCampaign() throws Exception {
        mvc.perform(get("/campaigns/{id}", campaignId).header("X-Tenant-Id", GLOBEX))
                .andExpect(status().isNotFound());
    }

    @Test
    void unknownId_is404() throws Exception {
        mvc.perform(get("/campaigns/{id}", UUID.randomUUID()).header("X-Tenant-Id", ACME))
                .andExpect(status().isNotFound());
    }

    @Test
    void list_showsSentAndFailedCounts() throws Exception {
        mvc.perform(get("/campaigns").param("search", uniqueName).header("X-Tenant-Id", ACME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].campaignId").value(campaignId.toString()))
                .andExpect(jsonPath("$.content[0].tenantId").value(ACME))
                .andExpect(jsonPath("$.content[0].channel").value("SMS"))
                .andExpect(jsonPath("$.content[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$.content[0].totalRecipients").value(5))
                .andExpect(jsonPath("$.content[0].sentCount").value(2))
                .andExpect(jsonPath("$.content[0].failedCount").value(1));
    }

    @Test
    void list_searchById_andFilters() throws Exception {
        mvc.perform(get("/campaigns").param("search", campaignId.toString()).header("X-Tenant-Id", ACME))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/campaigns").param("search", uniqueName).param("channel", "EMAIL").header("X-Tenant-Id", ACME))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/campaigns").param("search", uniqueName).param("status", "COMPLETED").header("X-Tenant-Id", ACME))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void list_neverShowsOtherTenantsCampaigns() throws Exception {
        mvc.perform(get("/campaigns").param("search", uniqueName).header("X-Tenant-Id", GLOBEX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void list_paging() throws Exception {
        mvc.perform(get("/campaigns").param("size", "1").param("page", "0").header("X-Tenant-Id", ACME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void list_badInput_is400() throws Exception {
        mvc.perform(get("/campaigns").param("status", "BOGUS").header("X-Tenant-Id", ACME))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/campaigns").param("sort", "noSuchField").header("X-Tenant-Id", ACME))
                .andExpect(status().isBadRequest());
    }

    private void insertJob(UUID recipientId, String status, int retryCount, String lastError, String attemptStatus) {
        UUID jobId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO notification_job (id, tenant_id, campaign_id, recipient_id, channel, status,
                                              retry_count, last_error, idempotency_key)
                VALUES (?, ?::uuid, ?, ?, 'SMS', ?, ?, ?, ?)
                """, jobId, ACME, campaignId, recipientId, status, retryCount, lastError,
                ACME + ":" + campaignId + ":" + recipientId + ":SMS");
        if (attemptStatus != null) {
            jdbc.update("""
                    INSERT INTO delivery_attempt (id, job_id, tenant_id, attempt_no, provider_status)
                    VALUES (?, ?, ?::uuid, 1, ?)
                    """, UUID.randomUUID(), jobId, ACME, attemptStatus);
        }
    }
}
