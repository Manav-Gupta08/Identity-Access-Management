package com.iam.application;

import com.iam.common.error.ApiException;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.PageRequest;
import com.iam.common.web.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class ApplicationQueries {

    private static final String BASE = """
            SELECT a.*, count(*) OVER () AS total,
                   (SELECT count(*) FROM oauth_clients c WHERE c.application_id = a.id AND c.status = 'ACTIVE') AS client_count,
                   (SELECT count(DISTINCT ur.membership_id) FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                    WHERE r.application_id = a.id) AS member_count
            FROM applications a WHERE a.organization_id = :organizationId
            """;

    private final JdbcClient jdbc;

    ApplicationQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(ApplicationView view, long total) {}

    @Transactional(readOnly = true)
    public PageResponse<ApplicationView> search(String search, String status, PageRequest page) {
        List<Row> rows = jdbc.sql(BASE + """
                         AND (cast(:search AS text) IS NULL OR strpos(lower(a.name), lower(:search)) > 0
                              OR strpos(lower(coalesce(a.description, '')), lower(:search)) > 0)
                         AND (cast(:status AS text) IS NULL OR a.status = :status)
                         ORDER BY lower(a.name) LIMIT :limit OFFSET :offset
                        """)
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("search", search == null || search.isBlank() ? null : search.trim())
                .param("status", status)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query((rs, n) -> new Row(application(rs), rs.getLong("total")))
                .list();
        long total = rows.isEmpty() ? 0 : rows.getFirst().total();
        return PageResponse.of(rows.stream().map(Row::view).toList(), page, total);
    }

    @Transactional(readOnly = true)
    public ApplicationView get(UUID id) {
        return jdbc.sql(BASE + " AND a.id = :id")
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("id", id)
                .query((rs, n) -> application(rs))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Application"));
    }

    @Transactional(readOnly = true)
    public List<ClientView> clients(UUID applicationId) {
        get(applicationId);
        return jdbc.sql("""
                        SELECT * FROM oauth_clients
                        WHERE application_id = :applicationId AND organization_id = :organizationId
                        ORDER BY status, created_at
                        """)
                .param("applicationId", applicationId)
                .param("organizationId", CurrentAccess.require().organizationId())
                .query((rs, n) -> client(rs))
                .list();
    }

    @Transactional(readOnly = true)
    public ClientView client(UUID applicationId, UUID id) {
        return clients(applicationId).stream()
                .filter(client -> client.id().equals(id))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("Client"));
    }

    private static ApplicationView application(ResultSet rs) throws SQLException {
        return new ApplicationView(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("type"),
                rs.getString("status"),
                rs.getString("launch_url"),
                rs.getString("audience"),
                rs.getBoolean("assignment_required"),
                rs.getInt("required_assurance_level"),
                PgArrays.strings(rs, "allowed_auth_methods"),
                rs.getLong("client_count"),
                rs.getLong("member_count"),
                Times.instant(rs, "created_at"),
                Times.instant(rs, "updated_at"),
                rs.getLong("version"));
    }

    private static ClientView client(ResultSet rs) throws SQLException {
        return new ClientView(
                rs.getObject("id", UUID.class),
                rs.getString("client_id"),
                rs.getString("name"),
                rs.getString("type"),
                rs.getString("auth_method"),
                rs.getString("secret_hint"),
                Times.instant(rs, "secret_rotated_at"),
                PgArrays.strings(rs, "grant_types"),
                PgArrays.strings(rs, "scopes"),
                PgArrays.strings(rs, "redirect_uris"),
                PgArrays.strings(rs, "post_logout_redirect_uris"),
                rs.getBoolean("require_consent"),
                rs.getInt("access_token_ttl_seconds"),
                rs.getInt("refresh_token_ttl_seconds"),
                rs.getString("status"),
                Times.instant(rs, "last_used_at"),
                Times.instant(rs, "created_at"),
                rs.getLong("version"));
    }
}
