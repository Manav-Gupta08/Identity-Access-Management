package com.iam.membership;

import com.iam.common.error.ApiException;
import com.iam.common.persistence.SearchPattern;
import com.iam.common.persistence.Times;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.PageRequest;
import com.iam.common.web.PageResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Read model for the member list. One query returns a page with roles and the total. */
@Component
public class MemberDirectory {

    private static final TypeReference<Map<String, String>> ATTRIBUTES = new TypeReference<>() {};
    private static final TypeReference<List<MemberView.RoleRef>> ROLES = new TypeReference<>() {};

    /** Sort keys are looked up here and never concatenated from input. */
    private static final Map<String, String> SORTS = Map.of(
            "name", "lower(display_name), id",
            "-name", "lower(display_name) DESC, id",
            "created", "created_at, id",
            "-created", "created_at DESC, id",
            "lastLogin", "last_login_at NULLS FIRST, id",
            "-lastLogin", "last_login_at DESC NULLS LAST, id");

    private static final String BASE = """
            WITH members AS (
                SELECT u.id, u.email, u.display_name, u.mfa_enabled, coalesce(u.locked_until > now(), false) AS locked,
                       CASE WHEN u.status = 'PENDING_VERIFICATION' AND m.status = 'ACTIVE' THEN 'PENDING' ELSE m.status END AS status,
                       m.id AS membership_id, m.job_title, m.department, m.attributes, m.last_login_at, m.created_at
                FROM organization_memberships m
                JOIN users u ON u.id = m.user_id
                WHERE m.organization_id = :organizationId
            )
            SELECT members.*, count(*) OVER () AS total,
                   (SELECT coalesce(json_agg(json_build_object('id', r.id, 'key', r.key, 'name', r.name,
                               'applicationId', r.application_id, 'applicationName', a.name)
                               ORDER BY r.application_id NULLS FIRST, r.name), '[]')
                    FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                    LEFT JOIN applications a ON a.id = r.application_id
                    WHERE ur.membership_id = members.membership_id) AS roles
            FROM members
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public MemberDirectory(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Filter(String search, String status, UUID roleId, Boolean mfa, String sort) {}

    private record Row(MemberView view, long total) {}

    @Transactional(readOnly = true)
    public PageResponse<MemberView> search(Filter filter, PageRequest page) {
        String order = SORTS.get(filter.sort() == null ? "name" : filter.sort());
        if (order == null) {
            throw ApiException.invalid("sort", "must be one of " + String.join(", ", SORTS.keySet()));
        }
        List<Row> rows = jdbc.sql(BASE + """
                         WHERE (cast(:search AS text) IS NULL OR email ILIKE :search OR display_name ILIKE :search
                                OR department ILIKE :search)
                           AND (cast(:status AS text) IS NULL OR status = :status)
                           AND (cast(:mfa AS boolean) IS NULL OR mfa_enabled = :mfa)
                           AND (cast(:roleId AS uuid) IS NULL OR EXISTS (SELECT 1 FROM user_roles ur
                                WHERE ur.membership_id = members.membership_id AND ur.role_id = :roleId))
                         ORDER BY\s""" + order + " LIMIT :limit OFFSET :offset")
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("search", SearchPattern.containing(filter.search()))
                .param("status", filter.status())
                .param("mfa", filter.mfa())
                .param("roleId", filter.roleId())
                .param("limit", page.size())
                .param("offset", page.offset())
                .query((rs, n) -> new Row(view(rs), rs.getLong("total")))
                .list();
        long total = rows.isEmpty() ? 0 : rows.getFirst().total();
        return PageResponse.of(rows.stream().map(Row::view).toList(), page, total);
    }

    @Transactional(readOnly = true)
    public MemberView get(UUID userId) {
        return jdbc.sql(BASE + " WHERE id = :userId")
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("userId", userId)
                .query((rs, n) -> view(rs))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Member"));
    }

    private MemberView view(ResultSet rs) throws SQLException {
        return new MemberView(
                rs.getObject("id", UUID.class),
                rs.getString("email"),
                rs.getString("display_name"),
                rs.getString("status"),
                rs.getBoolean("locked"),
                rs.getBoolean("mfa_enabled"),
                rs.getString("job_title"),
                rs.getString("department"),
                json.readValue(rs.getString("attributes"), ATTRIBUTES),
                json.readValue(rs.getString("roles"), ROLES),
                Times.instant(rs, "last_login_at"),
                Times.instant(rs, "created_at"));
    }
}
