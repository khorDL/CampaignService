package com.example.campaign.delivery;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.example.campaign.campaign.Channel;

@Component
public class ProviderClient {

    private final RestClient http;
    private final DeliveryProperties props;
    private final Environment env;

    public ProviderClient(DeliveryProperties props, Environment env) {
        this.props = props;
        this.env = env;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(5)); // a hung provider must not hold a job forever
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    private record ProviderResponse(UUID providerMessageId, String status, boolean duplicate) {
    }

    public SendResult send(Channel channel, String idempotencyKey, String to, String message,
                           UUID tenantId, UUID notificationId) {
        try {
            return http.post()
                    .uri(baseUrl() + "/provider/{channel}/send", channel.name().toLowerCase(Locale.ROOT))
                    .header("Idempotency-Key", idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("to", to, "message", message,
                            "tenantId", tenantId.toString(), "notificationId", notificationId.toString()))
                    .exchange((request, response) -> {
                        int code = response.getStatusCode().value();
                        if (code == 200) {
                            ProviderResponse body = response.bodyTo(ProviderResponse.class);
                            return new SendResult.Sent(body.providerMessageId(), body.duplicate());
                        }
                        if (code == 429) {
                            return new SendResult.RateLimited(retryAfter(response.getHeaders().getFirst("Retry-After")));
                        }
                        if (code >= 500) {
                            return new SendResult.Retryable("HTTP_" + code, "Provider server error");
                        }
                        return new SendResult.Permanent("HTTP_" + code, "Provider rejected the request");
                    });
        } catch (ResourceAccessException e) {
            // Timeout or connection refused: maybe delivered, maybe not. The Idempotency-Key makes retrying safe.
            return new SendResult.Retryable("TIMEOUT_OR_IO", e.getClass().getSimpleName());
        }
    }

    private static Duration retryAfter(String header) {
        try {
            return Duration.ofSeconds(Math.max(1, Long.parseLong(header)));
        } catch (NumberFormatException | NullPointerException e) {
            return Duration.ofSeconds(1);
        }
    }

    private String baseUrl() {
        if (props.providerBaseUrl() != null && !props.providerBaseUrl().isBlank()) {
            return props.providerBaseUrl();
        }
        String port = env.getProperty("local.server.port", env.getProperty("server.port", "8080"));
        return "http://localhost:" + port;
    }
}
