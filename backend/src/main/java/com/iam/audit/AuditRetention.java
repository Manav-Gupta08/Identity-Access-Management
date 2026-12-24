package com.iam.audit;

import com.iam.common.tenancy.SystemTransactional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Removes events older than each organization's retention period, through the one database function allowed to. */
@Component
public class AuditRetention {

    private final JdbcClient jdbc;

    AuditRetention(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @SystemTransactional
    public int apply() {
        return jdbc.sql("SELECT purge_expired_events()").query(Integer.class).single();
    }
}
