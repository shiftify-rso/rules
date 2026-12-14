package org.shiftify.rules.rule.api;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/v1/rules")
class RuleController {
    private final JdbcClient jdbc;
    private final JsonMapper json;

    RuleController(JdbcClient jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }

    @GetMapping
    @Transactional(readOnly = true)
    List<RuleView> list(@RequestParam(name = "department_id", required = false) UUID departmentId,
                        JwtAuthenticationToken authentication) {
        UUID orgId = Organization.from(authentication.getToken());
        jdbc.sql("select set_config('app.org_id', :orgId, true)").param("orgId", orgId.toString()).query(String.class).single();
        return jdbc.sql("""
                select id, type, scope, department_id, hard, weight, params::text as params,
                       enabled, created_at, updated_at
                from rules
                where cast(:departmentId as uuid) is null or scope = 'global' or department_id = :departmentId
                order by type, scope, department_id nulls first, id
                """)
                .param("departmentId", departmentId)
                .query((rs, row) -> new RuleView(rs.getObject("id", UUID.class), rs.getString("type"),
                        rs.getString("scope"), rs.getObject("department_id", UUID.class), rs.getBoolean("hard"),
                        rs.getBigDecimal("weight"), json.readTree(rs.getString("params")), rs.getBoolean("enabled"),
                        rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class)))
                .list();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    RuleView get(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        UUID orgId = Organization.from(authentication.getToken());
        setOrganization(orgId);
        try { return find(orgId, id); }
        catch (org.springframework.dao.EmptyResultDataAccessException missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @PostMapping
    @Transactional
    ResponseEntity<RuleView> create(@RequestBody RuleRequest request, JwtAuthenticationToken authentication) {
        UUID orgId = Organization.from(authentication.getToken());
        setOrganization(orgId);
        validate(request);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into rules (org_id, id, type, scope, department_id, hard, weight, params, enabled)
                values (:org, :id, :type, :scope, :department, :hard, :weight, cast(:params as jsonb), :enabled)
                """)
                .param("org", orgId).param("id", id).param("type", request.type())
                .param("scope", request.scope()).param("department", request.departmentId())
                .param("hard", request.hard()).param("weight", request.weight())
                .param("params", json.writeValueAsString(request.params()))
                .param("enabled", request.isEnabled()).update();
        return ResponseEntity.status(HttpStatus.CREATED).body(find(orgId, id));
    }

    @PutMapping("/{id}")
    @Transactional
    RuleView replace(@PathVariable UUID id, @RequestBody RuleRequest request, JwtAuthenticationToken authentication) {
        UUID orgId = Organization.from(authentication.getToken());
        setOrganization(orgId);
        validate(request);
        int changed = jdbc.sql("""
                update rules set type=:type, scope=:scope, department_id=:department, hard=:hard,
                       weight=:weight, params=cast(:params as jsonb), enabled=:enabled, updated_at=now()
                where org_id=:org and id=:id
                """)
                .param("org", orgId).param("id", id).param("type", request.type()).param("scope", request.scope())
                .param("department", request.departmentId()).param("hard", request.hard())
                .param("weight", request.weight()).param("params", json.writeValueAsString(request.params()))
                .param("enabled", request.isEnabled()).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return find(orgId, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        UUID orgId = Organization.from(authentication.getToken());
        setOrganization(orgId);
        int changed = jdbc.sql("delete from rules where org_id=:org and id=:id").param("org", orgId).param("id", id).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private RuleView find(UUID orgId, UUID id) {
        return jdbc.sql("""
                select id, type, scope, department_id, hard, weight, params::text as params,
                       enabled, created_at, updated_at from rules where org_id=:org and id=:id
                """).param("org", orgId).param("id", id).query((rs, row) -> new RuleView(rs.getObject("id", UUID.class),
                        rs.getString("type"), rs.getString("scope"), rs.getObject("department_id", UUID.class),
                        rs.getBoolean("hard"), rs.getBigDecimal("weight"), json.readTree(rs.getString("params")),
                        rs.getBoolean("enabled"), rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("updated_at", OffsetDateTime.class))).single();
    }

    private void setOrganization(UUID orgId) {
        jdbc.sql("select set_config('app.org_id', :orgId, true)").param("orgId", orgId.toString())
                .query(String.class).single();
    }

    private static void validate(RuleRequest rule) {
        if (rule.type() == null || !Set.of("max_hours_per_week", "min_rest_between_shifts",
                "required_skills", "min_seniority_count").contains(rule.type())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported rule type.");
        }
        if (!"global".equals(rule.scope()) && !"department".equals(rule.scope())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scope must be global or department.");
        }
        if (("global".equals(rule.scope()) && rule.departmentId() != null)
                || ("department".equals(rule.scope()) && rule.departmentId() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Department id must match the rule scope.");
        }
        if (rule.hard() == null || rule.weight() == null || rule.weight().signum() < 0
                || (!rule.hard() && rule.weight().signum() == 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Soft rules need a positive weight; weights cannot be negative.");
        }
        if (rule.params() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rule params are required.");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<ProblemDetail> duplicateRule() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "A rule of this type already exists at this scope.");
        problem.setProperty("code", "RULE_EXISTS");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    record RuleView(UUID id, String type, String scope, UUID departmentId, boolean hard, BigDecimal weight,
                    tools.jackson.databind.JsonNode params, boolean enabled, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
    record RuleRequest(String type, String scope, UUID departmentId, Boolean hard, BigDecimal weight,
                       Map<String, Object> params, Boolean enabled) {
        boolean isEnabled() { return enabled == null || enabled; }
    }
}
