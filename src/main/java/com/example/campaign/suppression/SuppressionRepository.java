package com.example.campaign.suppression;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.example.campaign.campaign.Channel;

public interface SuppressionRepository extends JpaRepository<SuppressionEntry, UUID> {

    Optional<SuppressionEntry> findByTenantIdAndRecipientRefAndChannel(UUID tenantId, String recipientRef, Channel channel);

    Page<SuppressionEntry> findByTenantId(UUID tenantId, Pageable pageable);

    boolean existsByTenantIdAndRecipientRefAndChannel(UUID tenantId, String recipientRef, Channel channel);
}
