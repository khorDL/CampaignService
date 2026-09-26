package com.example.campaign.suppression;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.campaign.campaign.Channel;
import com.example.campaign.shared.PageResponse;
import com.example.campaign.shared.TenantContext;
import com.example.campaign.shared.TenantId;

@RestController
@RequestMapping("/suppressions")
public class SuppressionController {

    private final SuppressionRepository repository;

    public SuppressionController(SuppressionRepository repository) {
        this.repository = repository;
    }

    public record SuppressionRequest(String recipientId, Channel channel) {
    }

    public record SuppressionView(UUID id, String recipientId, Channel channel) {
        static SuppressionView of(SuppressionEntry e) {
            return new SuppressionView(e.getId(), e.getRecipientRef(), e.getChannel());
        }
    }

    // No @Transactional here on purpose: if the insert hits the unique constraint, an
    // outer transaction would be marked rollback-only and the 200 below would become a 500.
    @PostMapping
    public ResponseEntity<SuppressionView> add(@RequestBody SuppressionRequest request) {
        TenantId tenantId = TenantContext.require();
        SuppressionEntry entry = SuppressionEntry.of(tenantId, request.recipientId(), request.channel());

        var existing = repository.findByTenantIdAndRecipientRefAndChannel(
                tenantId.value(), entry.getRecipientRef(), entry.getChannel());
        if (existing.isPresent()) {
            return ResponseEntity.ok(SuppressionView.of(existing.get()));
        }
        try {
            repository.saveAndFlush(entry);
        } catch (DataIntegrityViolationException raceLost) {
            // Another request inserted the same opt-out between our check and insert.
            return ResponseEntity.ok(SuppressionView.of(entry));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(SuppressionView.of(entry));
    }

    @GetMapping
    public PageResponse<SuppressionView> list(@PageableDefault(size = 50) Pageable pageable) {
        return PageResponse.of(repository.findByTenantId(TenantContext.require().value(), pageable),
                SuppressionView::of);
    }

    @DeleteMapping
    @Transactional
    public ResponseEntity<Void> remove(@RequestParam String recipientId, @RequestParam Channel channel) {
        repository.findByTenantIdAndRecipientRefAndChannel(TenantContext.require().value(), recipientId.trim(), channel)
                .ifPresent(repository::delete);
        return ResponseEntity.noContent().build();
    }
}
