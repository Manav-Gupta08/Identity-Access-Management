package com.iam.authorization;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Marks an organization's cached authorization data as outdated. Call it from every change that affects access. */
@Component
public class AuthorizationVersion {

    private final JdbcClient jdbc;

    public AuthorizationVersion(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void bump(UUID organizationId) {
        jdbc.sql("UPDATE organizations SET authz_version = authz_version + 1 WHERE id = :id")
                .param("id", organizationId)
                .update();
    }
}
