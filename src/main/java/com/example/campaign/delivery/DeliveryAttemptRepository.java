package com.example.campaign.delivery;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryAttemptRepository extends JpaRepository<DeliveryAttempt, UUID> {

    List<DeliveryAttempt> findByJobIdAndTenantIdOrderByAttemptNoAsc(UUID jobId, UUID tenantId);

    long countByJobId(UUID jobId);
}
