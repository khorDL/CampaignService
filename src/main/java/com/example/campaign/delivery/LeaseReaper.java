package com.example.campaign.delivery;

import java.sql.Timestamp;
import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LeaseReaper {

    private static final Logger log = LoggerFactory.getLogger(LeaseReaper.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public LeaseReaper(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.delivery.reaper-interval-ms:30000}")
    public void poll() {
        reclaimExpired();
    }

    public int reclaimExpired() {
        Timestamp now = Timestamp.from(clock.instant());
        int reclaimed = jdbc.update("""
                UPDATE notification_job
                SET status = 'PENDING', locked_until = NULL, next_attempt_at = ?, updated_at = ?
                WHERE status = 'PROCESSING' AND locked_until < ?
                """, now, now, now);
        if (reclaimed > 0) {
            log.warn("Reclaimed {} jobs whose worker lease expired (worker crash or timeout)", reclaimed);
        }
        return reclaimed;
    }
}
