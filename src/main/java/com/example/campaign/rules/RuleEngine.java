package com.example.campaign.rules;

import java.util.List;

import org.springframework.stereotype.Component;

@Component
public class RuleEngine {

    private final List<DeliveryRule> rules;

    public RuleEngine(List<DeliveryRule> rules) {
        this.rules = List.copyOf(rules);
    }

    public RuleDecision evaluate(DeliveryContext ctx) {
        for (DeliveryRule rule : rules) {
            RuleDecision decision = rule.evaluate(ctx);
            if (!decision.allowed()) {
                return decision;
            }
        }
        return RuleDecision.allow();
    }

    public List<String> ruleNames() {
        return rules.stream().map(DeliveryRule::name).toList();
    }
}
