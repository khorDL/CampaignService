package com.example.campaign.campaign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.example.campaign.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CreateCampaignIntegrationTest {

    private static final String ACME = "11111111-1111-1111-1111-111111111111";
    private static final String GLOBEX = "22222222-2222-2222-2222-222222222222"; // max_messages = 500

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void validUpload_returns202_andStoresEverything() throws Exception {
        String csv = """
                recipientId,email,phone
                r1,,+60111111111
                r2,,+60122222222
                r2,,+60122222222
                r3,,oops
                """;
        long usedBefore = usedMessages(ACME);

        String body = mvc.perform(upload(csv, "SMS").header("X-Tenant-Id", ACME))
                .andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.totalRecipients").value(2))
                .andExpect(jsonPath("$.duplicateRows").value(1))
                .andExpect(jsonPath("$.rejectedRows").value(1))
                .andExpect(jsonPath("$.errors[0].line").value(5))
                .andReturn().getResponse().getContentAsString();

        UUID id = UUID.fromString(JsonPath.read(body, "$.campaignId"));
        assertEquals(2, count("SELECT count(*) FROM recipient WHERE campaign_id = ?", id));
        // Regression: the value in the DB, not just the one in the response (merge() vs persist() bug).
        assertEquals(2, count("SELECT total_recipients FROM campaign WHERE id = ?", id));
        assertEquals(1, count("SELECT count(*) FROM outbox_event WHERE aggregate_id = ? AND type = 'CampaignCreated'", id));
        assertEquals(0, count("SELECT count(*) FROM notification_job WHERE campaign_id = ?", id)); // async: nothing sent yet
        assertEquals(usedBefore + 2, usedMessages(ACME));
    }

    @Test
    void wrongHeader_is400_andNothingIsStored() throws Exception {
        long before = count("SELECT count(*) FROM campaign");

        mvc.perform(upload("id,mail,mobile\nr1,,+60111111111\n", "SMS").header("X-Tenant-Id", ACME))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid CSV"));

        assertEquals(before, count("SELECT count(*) FROM campaign")); // transaction rolled back
    }

    @Test
    void overMessageQuota_is422_andEverythingRollsBack() throws Exception {
        StringBuilder csv = new StringBuilder("recipientId,email,phone\n");
        for (int i = 0; i < 501; i++) { // Globex allows 500
            csv.append("g").append(i).append(",,+601").append(String.format("%08d", i)).append('\n');
        }
        long campaignsBefore = count("SELECT count(*) FROM campaign");
        long usedBefore = usedMessages(GLOBEX);

        mvc.perform(upload(csv.toString(), "SMS").header("X-Tenant-Id", GLOBEX))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title").value("Credit limit exceeded"));

        assertEquals(campaignsBefore, count("SELECT count(*) FROM campaign"));
        assertEquals(0, count("SELECT count(*) FROM recipient WHERE recipient_ref = 'g0'"));
        assertEquals(usedBefore, usedMessages(GLOBEX));
    }

    @Test
    void tenThousandRows_areStreamedIn() throws Exception {
        StringBuilder csv = new StringBuilder("recipientId,email,phone\n");
        for (int i = 0; i < 10_000; i++) {
            csv.append("big-").append(i).append(",,+601").append(String.format("%08d", i)).append('\n');
        }

        String body = mvc.perform(upload(csv.toString(), "SMS").header("X-Tenant-Id", ACME))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.totalRecipients").value(10_000))
                .andReturn().getResponse().getContentAsString();

        UUID id = UUID.fromString(JsonPath.read(body, "$.campaignId"));
        assertEquals(10_000, count("SELECT count(*) FROM recipient WHERE campaign_id = ?", id));
    }

    @Test
    void missingTenant_is401() throws Exception {
        mvc.perform(upload("recipientId,email,phone\nr1,,+60111111111\n", "SMS"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownChannel_is400() throws Exception {
        mvc.perform(upload("recipientId,email,phone\nr1,,+60111111111\n", "FAX").header("X-Tenant-Id", ACME))
                .andExpect(status().isBadRequest());
    }

    private static MockMultipartHttpServletRequestBuilder upload(String csv, String channel) {
        MockMultipartFile file = new MockMultipartFile("file", "recipients.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));
        return (MockMultipartHttpServletRequestBuilder) multipart("/campaigns")
                .file(file)
                .param("name", "Test campaign")
                .param("channel", channel)
                .param("template", "Hello {{recipientId}}");
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private long usedMessages(String tenantId) {
        return jdbc.queryForObject("SELECT used_messages FROM tenant WHERE id = ?::uuid", Long.class, tenantId);
    }
}
