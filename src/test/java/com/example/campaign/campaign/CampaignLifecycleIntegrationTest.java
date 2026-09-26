package com.example.campaign.campaign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import com.example.campaign.TestcontainersConfiguration;
import com.example.campaign.outbox.OutboxPublisher;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CampaignLifecycleIntegrationTest {

    private static final String ACME = "11111111-1111-1111-1111-111111111111";
    private static final String GLOBEX = "22222222-2222-2222-2222-222222222222";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxPublisher outbox;
    @Autowired CampaignCompletionSweeper sweeper;

    @Test
    void allJobsDone_campaignCompletes_withEvent() throws Exception {
        UUID id = runningCampaign(4);
        setJobs(id, "SENT", 3);
        setJobs(id, "FAILED", 1);

        sweeper.sweep();

        assertEquals("COMPLETED", campaignStatus(id)); // something got through -> COMPLETED
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM outbox_event WHERE aggregate_id = ? AND type = 'CampaignFinished'", Long.class, id));
    }

    @Test
    void everythingFailed_campaignFails() throws Exception {
        UUID id = runningCampaign(3);
        setJobs(id, "FAILED", 3);

        sweeper.sweep();

        assertEquals("FAILED", campaignStatus(id));
    }

    @Test
    void jobsStillPending_campaignKeepsRunning() throws Exception {
        UUID id = runningCampaign(3);
        setJobs(id, "SENT", 2); // one still PENDING

        sweeper.sweep();

        assertEquals("RUNNING", campaignStatus(id));
    }

    @Test
    void sweepingTwice_finishesOnlyOnce() throws Exception {
        UUID id = runningCampaign(2);
        setJobs(id, "SENT", 2);

        sweeper.sweep();
        sweeper.sweep();

        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM outbox_event WHERE aggregate_id = ? AND type = 'CampaignFinished'", Long.class, id));
    }

    @Test
    void retryFailures_requeuesOnlyFailedJobs_andReopensCampaign() throws Exception {
        UUID id = runningCampaign(4);
        setJobs(id, "SENT", 2);
        jdbc.update("""
                UPDATE notification_job SET status = 'FAILED', retry_count = 5, last_error = 'HTTP_503'
                WHERE campaign_id = ? AND status = 'PENDING'""", id);
        sweeper.sweep();
        assertEquals("COMPLETED", campaignStatus(id));

        mvc.perform(post("/campaigns/{id}/retry-failures", id).header("X-Tenant-Id", ACME))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requeued").value(2))
                .andExpect(jsonPath("$.status").value("RUNNING"));

        assertEquals(2, jobs(id, "PENDING"));
        assertEquals(2, jobs(id, "SENT")); // untouched
        assertEquals(0, jdbc.queryForObject(
                "SELECT max(retry_count) FROM notification_job WHERE campaign_id = ? AND status = 'PENDING'", Integer.class, id));

        sweeper.sweep(); // must NOT re-finish: there is pending work again
        assertEquals("RUNNING", campaignStatus(id));
    }

    @Test
    void retryFailures_withNothingFailed_isHarmless() throws Exception {
        UUID id = runningCampaign(2);
        setJobs(id, "SENT", 2);
        sweeper.sweep();

        mvc.perform(post("/campaigns/{id}/retry-failures", id).header("X-Tenant-Id", ACME))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requeued").value(0))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void retryFailures_onScheduledCampaign_is409() throws Exception {
        UUID id = upload(2, "2099-01-01T00:00:00Z");

        mvc.perform(post("/campaigns/{id}/retry-failures", id).header("X-Tenant-Id", ACME))
                .andExpect(status().isConflict());
    }

    @Test
    void retryFailures_otherTenant_is404() throws Exception {
        UUID id = runningCampaign(1);
        setJobs(id, "FAILED", 1);

        mvc.perform(post("/campaigns/{id}/retry-failures", id).header("X-Tenant-Id", GLOBEX))
                .andExpect(status().isNotFound());
        assertEquals(1, jobs(id, "FAILED")); // Globex could not touch Acme's jobs
    }

    private UUID runningCampaign(int recipients) throws Exception {
        UUID id = upload(recipients, null);
        while (outbox.publishPending() > 0) {
            // CampaignCreated -> fan-out -> RUNNING with PENDING jobs
        }
        assertEquals("RUNNING", campaignStatus(id));
        return id;
    }

    private UUID upload(int recipients, String scheduleTime) throws Exception {
        String prefix = UUID.randomUUID().toString().substring(0, 8);
        StringBuilder csv = new StringBuilder("recipientId,email,phone\n");
        for (int i = 1; i <= recipients; i++) {
            csv.append(prefix).append('-').append(i).append(",,+601").append(String.format("%08d", i)).append('\n');
        }
        var req = multipart("/campaigns")
                .file(new MockMultipartFile("file", "r.csv", "text/csv", csv.toString().getBytes(StandardCharsets.UTF_8)));
        req.param("name", "Lifecycle " + prefix).param("channel", "SMS").param("template", "Hi")
                .header("X-Tenant-Id", ACME);
        if (scheduleTime != null) {
            req.param("scheduleTime", scheduleTime);
        }
        String body = mvc.perform(req).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.campaignId"));
    }

    private void setJobs(UUID campaignId, String newStatus, int n) {
        jdbc.update("""
                UPDATE notification_job SET status = ?
                WHERE id IN (SELECT id FROM notification_job WHERE campaign_id = ? AND status = 'PENDING' LIMIT ?)""",
                newStatus, campaignId, n);
    }

    private String campaignStatus(UUID id) {
        return jdbc.queryForObject("SELECT status FROM campaign WHERE id = ?", String.class, id);
    }

    private long jobs(UUID id, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM notification_job WHERE campaign_id = ? AND status = ?",
                Long.class, id, status);
    }
}
