package com.iam.authorization.role;

import com.iam.common.persistence.PgArrays;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads and writes which permissions roles carry, following inheritance where needed. */
@Component
class RolePermissions {

    private final JdbcClient jdbc;

    RolePermissions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Platform permissions the roles grant, including those inherited from parents. */
    Set<String> effective(Collection<UUID> roleIds) {
        return Set.copyOf(jdbc.sql("""
                        WITH RECURSIVE chain AS (
                            SELECT id, parent_role_id FROM roles WHERE id = ANY (:ids)
                            UNION
                            SELECT p.id, p.parent_role_id FROM chain c JOIN roles p ON p.id = c.parent_role_id
                        )
                        SELECT DISTINCT p.key
                        FROM chain c
                        JOIN role_permissions rp ON rp.role_id = c.id
                        JOIN permissions p ON p.id = rp.permission_id
                        WHERE p.application_id IS NULL
                        """)
                .param("ids", roleIds.toArray(UUID[]::new))
                .query(String.class)
                .list());
    }

    Set<String> direct(UUID roleId) {
        return Set.copyOf(jdbc.sql(
                        "SELECT p.key FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id WHERE rp.role_id = :id")
                .param("id", roleId)
                .query(String.class)
                .list());
    }

    /**
     * Replaces the direct permissions of a role.
     *
     * @param applicationId the application whose permissions the keys refer to, or null for the platform catalogue
     * @return how many of the keys exist; fewer than requested means some were unknown
     */
    int replace(UUID roleId, UUID applicationId, Set<String> keys) {
        jdbc.sql("DELETE FROM role_permissions WHERE role_id = :id")
                .param("id", roleId)
                .update();
        if (keys.isEmpty()) {
            return 0;
        }
        return jdbc.sql("""
                        INSERT INTO role_permissions (role_id, permission_id)
                        SELECT :roleId, id FROM permissions
                        WHERE key = ANY (:keys) AND application_id IS NOT DISTINCT FROM cast(:applicationId AS uuid)
                        """)
                .param("roleId", roleId)
                .param("keys", PgArrays.of(keys))
                .param("applicationId", applicationId)
                .update();
    }

    /** Whether making {@code parentId} the parent of {@code roleId} would close a loop. */
    boolean wouldCreateCycle(UUID roleId, UUID parentId) {
        return jdbc.sql("""
                        WITH RECURSIVE ancestors AS (
                            SELECT id, parent_role_id FROM roles WHERE id = :parentId
                            UNION
                            SELECT r.id, r.parent_role_id FROM ancestors a JOIN roles r ON r.id = a.parent_role_id
                        )
                        SELECT EXISTS (SELECT 1 FROM ancestors WHERE id = :roleId)
                        """)
                .param("parentId", parentId)
                .param("roleId", roleId)
                .query(Boolean.class)
                .single();
    }
}
