package com.example.campaign;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.example.campaign.delivery.DeliveryWorker;
import com.example.campaign.outbox.OutboxPublisher;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class StructuredLoggingIntegrationTest {

    private static final String ACME = "11111111-1111-1111-1111-111111111111";

    @Autowired Environment env;
    @Autowired OutboxPublisher outbox;
    @Autowired DeliveryWorker worker;

    @Test
    void logsAreJson_carryAllIds_followTheCorrelationId_andContainNoRawPhoneNumbers(CapturedOutput output) {
        String correlationId = "trace-" + ThreadLocalRandom.current().nextInt(1_000_000);
        String phone = "+601" + ThreadLocalRandom.current().nextLong(10_000_000L, 99_000_000L);

        upload("recipientId,email,phone\nlog-1,," + phone + "\n", correlationId);
        while (outbox.publishPending() > 0) {
            // fan-out (background: no HTTP request any more)
        }
        worker.runOnce(); // send (background)

        List<String> lines = output.getOut().lines().toList();
        String deliveryLine = lines.stream().filter(l -> l.contains("Delivery result") && l.contains(correlationId))
                .findFirst().orElseThrow(() -> new AssertionError("no delivery log line with our correlationId"));

        // JSON, one object per line
        assertTrue(deliveryLine.startsWith("{") && deliveryLine.endsWith("}"), deliveryLine);
        // every required field as its own JSON property
        for (String field : List.of("tenantId", "campaignId", "notificationId", "retryCount", "status", "correlationId")) {
            assertTrue(deliveryLine.contains("\"" + field + "\":"), "missing " + field + " in " + deliveryLine);
        }
        // the upload's correlation id followed the campaign into background work
        assertTrue(lines.stream().anyMatch(l -> l.contains("Campaign dispatched") && l.contains(correlationId)),
                "fan-out log should carry the upload's correlationId");
        // PII masking: the full phone number never appears in any log line
        assertFalse(output.getOut().contains(phone), "raw phone number leaked into logs");
        assertTrue(output.getOut().contains(phone.substring(0, 4) + "*"), "masked phone expected in provider log");
    }

    private void upload(String csv, String correlationId) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("name", "Logging test");
        form.add("channel", "SMS");
        form.add("template", "Hi");
        form.add("file", new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "recipients.csv";
            }
        });
        RestClient.create("http://localhost:" + env.getProperty("local.server.port"))
                .post().uri("/campaigns")
                .header("X-Tenant-Id", ACME)
                .header("X-Correlation-Id", correlationId)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }
}
