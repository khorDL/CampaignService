package com.example.campaign.provider;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.campaign.campaign.Channel;
import com.example.campaign.provider.ProviderSimulator.Outcome;
import com.example.campaign.provider.ProviderSimulator.SendCommand;

@RestController
@RequestMapping("/provider")
public class ProviderController {

    private final ProviderSimulator simulator;

    public ProviderController(ProviderSimulator simulator) {
        this.simulator = simulator;
    }

    public record SendRequest(String to, String message, UUID tenantId, UUID notificationId) {
    }

    public record SendResponse(UUID providerMessageId, String status, boolean duplicate) {
    }

    @PostMapping("/{channel}/send")
    public ResponseEntity<?> send(@PathVariable String channel,
                                  @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                                  @RequestBody SendRequest request) throws InterruptedException {
        Channel ch = Channel.valueOf(channel.toUpperCase(Locale.ROOT)); // bad value -> 400 via handler
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 255) {
            throw new IllegalArgumentException("Idempotency-Key header is required (max 255 chars)");
        }
        if (request.to() == null || request.to().isBlank()) {
            throw new IllegalArgumentException("'to' is required");
        }
        if (request.message() == null || request.message().isBlank()) {
            throw new IllegalArgumentException("'message' is required");
        }

        Outcome outcome = simulator.send(new SendCommand(ch, idempotencyKey, request.to(), request.message(),
                request.tenantId(), request.notificationId()));

        return switch (outcome) {
            case Outcome.Accepted a -> ResponseEntity.ok(
                    new SendResponse(a.providerMessageId(), "ACCEPTED", a.duplicate()));
            case Outcome.RateLimited r -> ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(Math.max(1, (r.retryAfter().toMillis() + 999) / 1000)))
                    .body(Map.of("error", "rate_limited", "retryAfterMs", r.retryAfter().toMillis()));
            case Outcome.Failed f -> ResponseEntity.status(f.httpStatus())
                    .body(Map.of("error", "provider_error", "reason", f.reason()));
        };
    }
}
