package com.example.campaign.shared;

import java.util.UUID;

public record TenantId(UUID value) {

    public TenantId {
        if (value == null) {
            throw new IllegalArgumentException("Tenant id must not be null");
        }
    }

    public static TenantId of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Tenant id must not be blank");
        }
        return new TenantId(UUID.fromString(raw.trim()));
    }
}
