package com.example.campaign.delivery;

import java.time.Duration;
import java.util.UUID;

import com.example.campaign.rules.RuleDecision;

public sealed interface SendResult {

    record Sent(UUID providerMessageId, boolean duplicate) implements SendResult {
    }

    record RateLimited(Duration retryAfter) implements SendResult {
    }

    record Retryable(String code, String detail) implements SendResult {
    }

    record Permanent(String code, String detail) implements SendResult {
    }

    record CircuitOpen(Duration retryAfter) implements SendResult {
    }

    record Blocked(RuleDecision decision) implements SendResult {
    }
}
