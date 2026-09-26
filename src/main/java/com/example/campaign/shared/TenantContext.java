package com.example.campaign.shared;

public final class TenantContext {

    private static final ThreadLocal<TenantId> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(TenantId tenantId) {
        HOLDER.set(tenantId);
    }

    public static TenantId getOrNull() {
        return HOLDER.get();
    }

    public static TenantId require() {
        TenantId tenantId = HOLDER.get();
        if (tenantId == null) {
            throw new IllegalStateException("No tenant in context");
        }
        return tenantId;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
