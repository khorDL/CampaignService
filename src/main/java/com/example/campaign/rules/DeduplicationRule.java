package com.example.campaign.rules;

import java.sql.Timestamp;
import java.time.Duration;

import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@Order(20)
public class DeduplicationRule implements DeliveryRule {

    private final JdbcTemplate jdbc;
    private final Duration window;

    public DeduplicationRule(JdbcTemplate jdbc, RulesProperties props) {
        this.jdbc = jdbc;
        this.window = Duration.ofMinutes(props.dedupWindowMinutes());
    }

    @Override
    public String name() {
        return "Deduplication";
    }

    @Override
    public RuleDecision evaluate(DeliveryContext ctx) {
        Boolean duplicate = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM notification_job
                               WHERE content_hash = ? AND status = 'SENT'
                                 AND updated_at >= ? AND id <> ?)
                """, Boolean.class, ctx.contentHash(), Timestamp.from(ctx.now().minus(window)), ctx.jobId());
        return Boolean.TRUE.equals(duplicate)
                ? RuleDecision.discard(name(), "Duplicate: exact message sent in last " + window.toMinutes() + " mins")
                : RuleDecision.allow();
    }
}
