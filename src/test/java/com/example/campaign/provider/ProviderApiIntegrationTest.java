package com.example.campaign.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.example.campaign.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProviderApiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void send_isAccepted_andWrittenToDatabase() throws Exception {
        String key = "it-" + UUID.randomUUID();

        send("sms", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.duplicate").value(false));

        assertEquals("+60123456789", jdbc.queryForObject(
                "SELECT to_address FROM provider_message WHERE idempotency_key = ?", String.class, key));
    }

    @Test
    void sameIdempotencyKeyTwice_isDeliveredOnce() throws Exception {
        String key = "it-" + UUID.randomUUID();

        String first = send("email", key).andReturn().getResponse().getContentAsString();
        String second = send("email", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true))
                .andReturn().getResponse().getContentAsString();

        assertEquals((String) JsonPath.read(first, "$.providerMessageId"),
                (String) JsonPath.read(second, "$.providerMessageId"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM provider_message WHERE idempotency_key = ?", Integer.class, key));
    }

    @Test
    void noTenantHeaderNeeded_providerIsAnExternalApi() throws Exception {
        send("push", "it-" + UUID.randomUUID()).andExpect(status().isOk());
    }

    @Test
    void missingIdempotencyKey_is400() throws Exception {
        mvc.perform(post("/provider/sms/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":\"+60123456789\",\"message\":\"Hi\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownChannel_is400() throws Exception {
        send("fax", "it-" + UUID.randomUUID()).andExpect(status().isBadRequest());
    }

    @Test
    void over100PerMinute_is429_withRetryAfter() throws Exception {
        // Uses PUSH only in this test so other tests' SMS/EMAIL buckets are untouched.
        int ok = 0;
        int limited = 0;
        for (int i = 0; i < 105; i++) {
            int code = send("push", "rl-" + UUID.randomUUID()).andReturn().getResponse().getStatus();
            if (code == 200) {
                ok++;
            } else if (code == 429) {
                limited++;
            }
        }
        assertEquals(105, ok + limited);
        assertEquals(true, ok <= 100, "provider let through " + ok + " requests in one minute");
        send("push", "rl-final").andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.error").value("rate_limited"));
    }

    private ResultActions send(String channel, String key) throws Exception {
        return mvc.perform(post("/provider/{channel}/send", channel)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"to\":\"+60123456789\",\"message\":\"Hello\"}"));
    }
}
