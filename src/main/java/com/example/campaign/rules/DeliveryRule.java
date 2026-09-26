package com.example.campaign.rules;

public interface DeliveryRule {

    String name();

    RuleDecision evaluate(DeliveryContext ctx);
}
