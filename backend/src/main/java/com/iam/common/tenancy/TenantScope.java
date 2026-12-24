package com.iam.common.tenancy;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The organization and user the current thread acts for. {@link TenantAwareTransactionManager} copies it into every
 * database transaction, where row-level security enforces it. With no scope set, tenant tables appear empty.
 */
public record TenantScope(UUID organizationId, UUID userId) {

    private static final TenantScope NONE = new TenantScope(null, null);
    private static final ThreadLocal<TenantScope> CURRENT = ThreadLocal.withInitial(() -> NONE);

    public static TenantScope current() {
        return CURRENT.get();
    }

    public static void set(UUID organizationId, UUID userId) {
        CURRENT.set(new TenantScope(organizationId, userId));
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs work for a given organization, then restores the previous scope. */
    public static <T> T callAs(UUID organizationId, UUID userId, Supplier<T> work) {
        TenantScope previous = CURRENT.get();
        CURRENT.set(new TenantScope(organizationId, userId));
        try {
            return work.get();
        } finally {
            CURRENT.set(previous);
        }
    }
}
