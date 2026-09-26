package com.example.campaign.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.example.campaign.campaign.Channel;

class RuleEngineTest {

    private final List<String> called = new ArrayList<>();

    private DeliveryRule rule(String name, RuleDecision decision) {
        return new DeliveryRule() {
            @Override public String name() { return name; }
            @Override public RuleDecision evaluate(DeliveryContext ctx) {
                called.add(name);
                return decision;
            }
        };
    }

    @Test
    void allAllow_isAllowed() {
        RuleEngine engine = new RuleEngine(List.of(rule("a", RuleDecision.allow()), rule("b", RuleDecision.allow())));
        assertTrue(engine.evaluate(ctx()).allowed());
        assertEquals(List.of("a", "b"), called);
    }

    @Test
    void firstBlockingRuleWins_andLaterRulesDontRun() {
        RuleEngine engine = new RuleEngine(List.of(
                rule("suppression", RuleDecision.skip("suppression", "unsubscribed")),
                rule("dnd", RuleDecision.delay("dnd", "night", Instant.EPOCH))));

        RuleDecision d = engine.evaluate(ctx());

        assertEquals(RuleAction.SKIP, d.action());
        assertEquals(List.of("suppression"), called); // no point checking DND for a skipped message
    }

    private static DeliveryContext ctx() {
        return new DeliveryContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "r1", Channel.SMS,
                "+60123456789", "+60123456789", null, "Hi", "h", false, Instant.EPOCH);
    }
}
