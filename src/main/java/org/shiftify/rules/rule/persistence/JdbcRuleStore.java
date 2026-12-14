package org.shiftify.rules.rule.persistence;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.application.RuleExists;
import org.shiftify.rules.rule.application.RuleStore;
import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcRuleStore implements RuleStore {
    private static final String COLUMNS = "id, type, department_id, hard, weight, params::text AS params, enabled";
    private static final TypeReference<Map<String, Object>> PARAMS = new TypeReference<>() { };

    private final JdbcClient jdbc;
    private final Tenant tenant;
    private final JsonMapper json;
    private final RowMapper<Rule> mapper;

    JdbcRuleStore(JdbcClient jdbc, Tenant tenant, JsonMapper json) {
        this.jdbc = jdbc;
        this.tenant = tenant;
        this.json = json;
        this.mapper = (row, number) -> new Rule(row.getObject("id", UUID.class).toString(),
                RuleType.parse(row.getString("type")).orElseThrow(), row.getObject("department_id", UUID.class),
                row.getBoolean("hard"), row.getBigDecimal("weight"), json.readValue(row.getString("params"), PARAMS),
                row.getBoolean("enabled"));
    }

    @Override
    public List<Rule> list(UUID orgId, @Nullable UUID departmentId) {
        tenant.use(orgId);
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM rules
                        WHERE CAST(:department AS uuid) IS NULL OR department_id IS NULL OR department_id = :department
                        ORDER BY type, department_id NULLS FIRST, id
                        """)
                .param("department", departmentId)
                .query(mapper)
                .list();
    }

    @Override
    public Optional<Rule> find(UUID orgId, UUID id) {
        tenant.use(orgId);
        return jdbc.sql("SELECT " + COLUMNS + " FROM rules WHERE id = :id").param("id", id).query(mapper).optional();
    }

    @Override
    public void insert(UUID orgId, UUID id, Rule rule) {
        tenant.use(orgId);
        try {
            jdbc.sql("""
                            INSERT INTO rules (org_id, id, type, scope, department_id, hard, weight, params, enabled)
                            VALUES (:orgId, :id, :type, :scope, :department, :hard, :weight, CAST(:params AS jsonb), :enabled)
                            """)
                    .param("orgId", orgId)
                    .param("id", id)
                    .params(values(rule))
                    .update();
        } catch (DuplicateKeyException duplicate) {
            throw new RuleExists();
        }
    }

    @Override
    public boolean update(UUID orgId, UUID id, Rule rule) {
        tenant.use(orgId);
        try {
            return jdbc.sql("""
                            UPDATE rules SET type = :type, scope = :scope, department_id = :department, hard = :hard,
                                   weight = :weight, params = CAST(:params AS jsonb), enabled = :enabled, updated_at = now()
                            WHERE id = :id
                            """)
                    .param("id", id)
                    .params(values(rule))
                    .update() == 1;
        } catch (DuplicateKeyException duplicate) {
            throw new RuleExists();
        }
    }

    @Override
    public boolean delete(UUID orgId, UUID id) {
        tenant.use(orgId);
        return jdbc.sql("DELETE FROM rules WHERE id = :id").param("id", id).update() == 1;
    }

    private Map<String, Object> values(Rule rule) {
        var values = new java.util.HashMap<String, Object>();
        values.put("type", rule.type().value());
        values.put("scope", rule.scope());
        values.put("department", rule.departmentId());
        values.put("hard", rule.hard());
        values.put("weight", rule.weight());
        values.put("params", json.writeValueAsString(rule.params()));
        values.put("enabled", rule.enabled());
        return values;
    }
}
