package org.shiftify.rules.rule.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Sets the organization for row-level security, for the rest of the current transaction. */
@Component
class Tenant {
    private final JdbcClient jdbc;

    Tenant(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void use(UUID orgId) {
        jdbc.sql("SELECT set_config('app.org_id', :orgId, true)")
                .param("orgId", orgId.toString())
                .query(String.class)
                .single();
    }
}
