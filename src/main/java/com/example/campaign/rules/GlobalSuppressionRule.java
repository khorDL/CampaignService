package com.example.campaign.rules;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.example.campaign.suppression.SuppressionRepository;

@Component
@Order(10)
public class GlobalSuppressionRule implements DeliveryRule {

    public static final String REASON = "Recipient unsubscribed";

    private final SuppressionRepository suppressions;

    public GlobalSuppressionRule(SuppressionRepository suppressions) {
        this.suppressions = suppressions;
    }

    @Override
    public String name() {
        return "GlobalSuppression";
    }

    @Override
    public RuleDecision evaluate(DeliveryContext ctx) {
        boolean optedOut = suppressions.existsByTenantIdAndRecipientRefAndChannel(
                ctx.tenantId(), ctx.recipientRef(), ctx.channel());
        return optedOut ? RuleDecision.skip(name(), REASON) : RuleDecision.allow();
    }
}
