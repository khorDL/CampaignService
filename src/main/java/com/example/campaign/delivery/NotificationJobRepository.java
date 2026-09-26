package com.example.campaign.delivery;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationJobRepository extends JpaRepository<NotificationJob, UUID> {

    @Query(value = """
            SELECT * FROM notification_job
            WHERE status = 'PENDING' AND channel = :channel AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<NotificationJob> lockDue(@Param("channel") String channel, @Param("now") Instant now,
                                  @Param("limit") int limit);
}
