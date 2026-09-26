package com.example.campaign.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.example.campaign.campaign.Channel;

class DndWindowRuleTest {

    private final DndWindowRule rule = new DndWindowRule(
            new RulesProperties(LocalTime.of(22, 0), LocalTime.of(8, 0), ZoneId.of("Asia/Kuala_Lumpur"), 5));

    private static final String KL_PHONE = "+60123456789";
    private static final String LONDON_PHONE = "+447911123456";

    @Test
    void daytime_isAllowed() {
        assertTrue(rule.evaluate(ctx(Channel.SMS, KL_PHONE, false, "2026-01-15T04:00:00Z")).allowed()); // 12:00 KL
    }

    @Test
    void lateEvening_isDelayedUntil8amNextDay() {
        RuleDecision d = rule.evaluate(ctx(Channel.SMS, KL_PHONE, false, "2026-01-15T15:30:00Z")); // 23:30 KL

        assertEquals(RuleAction.DELAY, d.action());
        assertEquals(Instant.parse("2026-01-16T00:00:00Z"), d.delayUntil()); // 08:00 KL on the 16th
    }

    @Test
    void earlyMorning_isDelayedUntil8amSameDay() {
        RuleDecision d = rule.evaluate(ctx(Channel.PUSH, KL_PHONE, false, "2026-01-15T19:00:00Z")); // 03:00 KL on the 16th

        assertEquals(RuleAction.DELAY, d.action());
        assertEquals(Instant.parse("2026-01-16T00:00:00Z"), d.delayUntil());
    }

    @Test
    void boundaries_22isQuiet_08isNot() {
        assertEquals(RuleAction.DELAY, rule.evaluate(ctx(Channel.SMS, KL_PHONE, false, "2026-01-15T14:00:00Z")).action()); // 22:00 KL
        assertTrue(rule.evaluate(ctx(Channel.SMS, KL_PHONE, false, "2026-01-15T00:00:00Z")).allowed());                  // 08:00 KL
    }

    @Test
    void transactional_ignoresQuietHours() { // an OTP at 23:30 must still go out
        assertTrue(rule.evaluate(ctx(Channel.SMS, KL_PHONE, true, "2026-01-15T15:30:00Z")).allowed());
    }

    @Test
    void email_ignoresQuietHours() {
        assertTrue(rule.evaluate(ctx(Channel.EMAIL, KL_PHONE, false, "2026-01-15T15:30:00Z")).allowed());
    }

    @Test
    void usesRecipientsTimezone_notTheServers() {
        // 15:30 UTC = 23:30 in KL (quiet) but 15:30 in London (fine)
        assertTrue(rule.evaluate(ctx(Channel.SMS, LONDON_PHONE, false, "2026-01-15T15:30:00Z")).allowed());
        // 23:30 UTC = 07:30 KL next morning (quiet) and 23:30 London (quiet)
        RuleDecision london = rule.evaluate(ctx(Channel.SMS, LONDON_PHONE, false, "2026-01-15T23:30:00Z"));
        assertEquals(Instant.parse("2026-01-16T08:00:00Z"), london.delayUntil()); // 08:00 London
    }

    private static DeliveryContext ctx(Channel channel, String phone, boolean transactional, String nowUtc) {
        return new DeliveryContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "r1", channel,
                phone, phone, null, "Hi", "hash", transactional, Instant.parse(nowUtc));
    }
}
