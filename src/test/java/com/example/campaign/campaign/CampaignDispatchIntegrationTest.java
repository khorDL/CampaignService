package com.example.campaign.campaign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.example.campaign.TestcontainersConfiguration;
import com.example.campaign.campaign.Channel;
import com.example.campaign.delivery.JobFanOut;
import com.example.campaign.outbox.OutboxPublisher;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CampaignDispatchIntegrationTest {

    private static final String ACME = "11111111-1111-1111-1111-111111111111";
    private static final String GLOBEX = "22222222-2222-2222-2222-222222222222";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxPublisher outboxPublisher;
    @Autowired DueCampaignPoller duePoller;
    @Autowired CampaignDispatcher dispatcher;
    @Autowired JobFanOut fanOut;

    @Test
    void createdCampaign_isFannedOut_andSuppressedRecipientIsSkipped() throws Exception {
        String prefix = unique();
        suppress(ACME, prefix + "-2", "SMS");
        UUID id = createCampaign(ACME, prefix, null);

        // Before the outbox is processed: nothing has happened yet (async).
        assertEquals("SCHEDULED", campaignStatus(id));
        assertEquals(0, jobCount(id, null));

        publishAllOutboxEvents();

        assertEquals("RUNNING", campaignStatus(id));
        assertEquals(3, jobCount(id, "PENDING"));
        assertEquals(1, jobCount(id, "SKIPPED"));
        assertEquals("Recipient unsubscribed", jdbc.queryForObject("""
                SELECT j.last_error FROM notification_job j JOIN recipient r ON r.id = j.recipient_id
                WHERE j.campaign_id = ? AND r.recipient_ref = ?""", String.class, id, prefix + "-2"));
        assertNotNull(jdbc.queryForObject(
                "SELECT published_at FROM outbox_event WHERE aggregate_id = ?", Instant.class, id));
    }

    @Test
    void dispatchIsIdempotent_noDuplicateJobs() throws Exception {
        UUID id = createCampaign(ACME, unique(), null);
        publishAllOutboxEvents();
        assertEquals(4, jobCount(id, null));

        // Duplicate event / second instance / retry: nothing changes.
        assertFalse(dispatcher.dispatch(id));
        JobFanOut.Result again = fanOut.createJobs(id, UUID.fromString(ACME), Channel.SMS, Instant.now());
        assertEquals(0, again.inserted());
        assertEquals(4, jobCount(id, null));
    }

    @Test
    void futureCampaign_waitsUntilDue_thenPollerStartsIt() throws Exception {
        UUID id = createCampaign(ACME, unique(), "2099-01-01T09:00:00+08:00");

        publishAllOutboxEvents();
        duePoller.dispatchDue();
        assertEquals("SCHEDULED", campaignStatus(id));
        assertEquals(0, jobCount(id, null));

        // Time passes (simulated by moving the schedule into the past).
        jdbc.update("UPDATE campaign SET schedule_time = now() - interval '1 minute' WHERE id = ?", id);
        duePoller.dispatchDue();

        assertEquals("RUNNING", campaignStatus(id));
        assertEquals(4, jobCount(id, "PENDING"));
    }

    @Test
    void suppressionIsTenantScoped() throws Exception {
        String prefix = unique();
        suppress(GLOBEX, prefix + "-1", "SMS");   // Globex's opt-out...
        UUID id = createCampaign(ACME, prefix, null); // ...must not affect Acme

        publishAllOutboxEvents();

        assertEquals(4, jobCount(id, "PENDING"));
        assertEquals(0, jobCount(id, "SKIPPED"));
    }

    @Test
    void suppressionOnOtherChannel_doesNotSkip() throws Exception {
        String prefix = unique();
        suppress(ACME, prefix + "-1", "EMAIL"); // opted out of EMAIL, campaign is SMS
        UUID id = createCampaign(ACME, prefix, null);

        publishAllOutboxEvents();

        assertEquals(0, jobCount(id, "SKIPPED"));
    }

    @Test
    void suppressionApi_isIdempotent() throws Exception {
        String body = "{\"recipientId\":\"api-" + unique() + "\",\"channel\":\"SMS\"}";

        mvc.perform(post("/suppressions").header("X-Tenant-Id", ACME)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(post("/suppressions").header("X-Tenant-Id", ACME)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        String recipientId = JsonPath.read(body, "$.recipientId");
        mvc.perform(delete("/suppressions").param("recipientId", recipientId).param("channel", "SMS")
                        .header("X-Tenant-Id", ACME))
                .andExpect(status().isNoContent());
        mvc.perform(get("/suppressions").header("X-Tenant-Id", ACME))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.recipientId == '" + recipientId + "')]").isEmpty());
    }

    private void publishAllOutboxEvents() {
        while (outboxPublisher.publishPending() > 0) {
            // drain: other test classes may have left events behind
        }
    }

    private UUID createCampaign(String tenant, String prefix, String scheduleTime) throws Exception {
        StringBuilder csv = new StringBuilder("recipientId,email,phone\n");
        for (int i = 1; i <= 4; i++) {
            csv.append(prefix).append('-').append(i).append(",,+6011111111").append(i).append('\n');
        }
        MockMultipartHttpServletRequestBuilder req = multipart("/campaigns");
        req.file(new MockMultipartFile("file", "r.csv", "text/csv", csv.toString().getBytes(StandardCharsets.UTF_8)));
        req.param("name", "Dispatch " + prefix).param("channel", "SMS").param("template", "Hi")
                .header("X-Tenant-Id", tenant);
        if (scheduleTime != null) {
            req.param("scheduleTime", scheduleTime);
        }
        String body = mvc.perform(req).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.campaignId"));
    }

    private void suppress(String tenant, String recipientId, String channel) throws Exception {
        mvc.perform(post("/suppressions").header("X-Tenant-Id", tenant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientId\":\"" + recipientId + "\",\"channel\":\"" + channel + "\"}"))
                .andExpect(status().isCreated());
    }

    private String campaignStatus(UUID id) {
        return jdbc.queryForObject("SELECT status FROM campaign WHERE id = ?", String.class, id);
    }

    private long jobCount(UUID campaignId, String status) {
        return status == null
                ? jdbc.queryForObject("SELECT count(*) FROM notification_job WHERE campaign_id = ?", Long.class, campaignId)
                : jdbc.queryForObject("SELECT count(*) FROM notification_job WHERE campaign_id = ? AND status = ?",
                        Long.class, campaignId, status);
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
