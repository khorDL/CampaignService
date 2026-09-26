package com.example.campaign.campaign;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

public interface CampaignRepository extends JpaRepository<Campaign, UUID>, JpaSpecificationExecutor<Campaign> {

    Optional<Campaign> findByIdAndTenantId(UUID id, UUID tenantId);

    long countByTenantId(UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("SELECT c FROM Campaign c WHERE c.id = :id")
    Optional<Campaign> tryLock(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Campaign c WHERE c.id = :id AND c.tenantId = :tenantId")
    Optional<Campaign> lockForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

    @Query(value = """
            SELECT c.id FROM campaign c
            WHERE c.status = 'RUNNING'
              AND NOT EXISTS (SELECT 1 FROM notification_job j
                              WHERE j.campaign_id = c.id AND j.status IN ('PENDING', 'PROCESSING'))
            ORDER BY c.created_at
            LIMIT :limit
            """, nativeQuery = true)
    List<UUID> findFinishedRunningIds(@Param("limit") int limit);

    @Query("""
            SELECT c.id FROM Campaign c
            WHERE c.status = :status
              AND (c.scheduleTime IS NULL OR c.scheduleTime <= :now)
            ORDER BY c.createdAt
            """)
    List<UUID> findDueIds(@Param("status") CampaignStatus status, @Param("now") OffsetDateTime now,
                          Pageable limit);

    final class Filters {

        private Filters() {
        }

        public static Specification<Campaign> tenant(UUID tenantId) {
            return (root, query, cb) -> cb.equal(root.get("tenantId"), tenantId);
        }

        public static Specification<Campaign> status(CampaignStatus status) {
            return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
        }

        public static Specification<Campaign> channel(Channel channel) {
            return channel == null ? null : (root, query, cb) -> cb.equal(root.get("channel"), channel);
        }

        public static Specification<Campaign> search(String text) {
            if (text == null || text.isBlank()) {
                return null;
            }
            String trimmed = text.trim();
            try {
                UUID id = UUID.fromString(trimmed);
                return (root, query, cb) -> cb.equal(root.get("id"), id);
            } catch (IllegalArgumentException notAUuid) {
                String pattern = "%" + trimmed.toLowerCase()
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                return (root, query, cb) -> cb.like(cb.lower(root.get("name")), pattern, '\\');
            }
        }
    }
}
