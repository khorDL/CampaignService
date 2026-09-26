package com.example.campaign.rules;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.example.campaign.campaign.Channel;

@Component
@Order(30)
public class DndWindowRule implements DeliveryRule {

    private final RulesProperties props;

    public DndWindowRule(RulesProperties props) {
        this.props = props;
    }

    @Override
    public String name() {
        return "DndWindow";
    }

    @Override
    public RuleDecision evaluate(DeliveryContext ctx) {
        if (ctx.transactional() || ctx.channel() == Channel.EMAIL) {
            return RuleDecision.allow();
        }
        ZoneId zone = TimezoneResolver.resolve(ctx.timezone(), ctx.phone(), props.defaultTimezone());
        ZonedDateTime local = ctx.now().atZone(zone);
        if (!isQuietTime(local.toLocalTime())) {
            return RuleDecision.allow();
        }
        ZonedDateTime resume = nextEnd(local);
        return RuleDecision.delay(name(),
                "Outside social hours (" + props.dndStart() + "-" + props.dndEnd() + " " + zone + ")",
                resume.toInstant());
    }

    boolean isQuietTime(LocalTime t) {
        LocalTime start = props.dndStart();
        LocalTime end = props.dndEnd();
        return start.isAfter(end)
                ? !t.isBefore(start) || t.isBefore(end)   // e.g. 22:00-08:00
                : !t.isBefore(start) && t.isBefore(end);  // e.g. 01:00-05:00
    }

    private ZonedDateTime nextEnd(ZonedDateTime local) {
        ZonedDateTime todayEnd = local.with(props.dndEnd()).withSecond(0).withNano(0);
        return local.toLocalTime().isBefore(props.dndEnd()) ? todayEnd : todayEnd.plusDays(1);
    }
}
