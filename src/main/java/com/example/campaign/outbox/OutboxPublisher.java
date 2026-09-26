package com.example.campaign.outbox;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    static final int BATCH_SIZE = 50;

    private final OutboxEventRepository repository;
    private final ApplicationEventPublisher broker;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OutboxPublisher(OutboxEventRepository repository, ApplicationEventPublisher broker,
                           TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.broker = broker;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    public void poll() {
        publishPending();
    }

    public int publishPending() {
        Integer published = tx.execute(status -> {
            List<OutboxEvent> batch = repository.claimUnpublished(BATCH_SIZE);
            int ok = 0;
            for (OutboxEvent event : batch) {
                try {
                    broker.publishEvent(OutboxMessage.from(event));
                    event.markPublished(clock.instant()); // saved when this transaction commits
                    ok++;
                } catch (RuntimeException e) {
                    // Leave it unpublished: it is retried on the next poll (at-least-once).
                    log.warn("Outbox event failed, will retry eventId={} type={} aggregateId={} error={}",
                            event.getId(), event.getType(), event.getAggregateId(), e.toString(), e);
                }
            }
            return ok;
        });
        return published == null ? 0 : published;
    }
}
