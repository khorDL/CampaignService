package com.example.campaign.rules;

import java.time.Instant;

public record RuleDecision(RuleAction action, String rule, String reason, Instant delayUntil) {

    private static final RuleDecision ALLOW = new RuleDecision(RuleAction.ALLOW, null, null, null);

    public static RuleDecision allow() {
        return ALLOW;
    }

    public static RuleDecision skip(String rule, String reason) {
        return new RuleDecision(RuleAction.SKIP, rule, reason, null);
    }

    public static RuleDecision discard(String rule, String reason) {
        return new RuleDecision(RuleAction.DISCARD, rule, reason, null);
    }

    public static RuleDecision delay(String rule, String reason, Instant until) {
        return new RuleDecision(RuleAction.DELAY, rule, reason, until);
    }

    public boolean allowed() {
        return action == RuleAction.ALLOW;
    }
}
