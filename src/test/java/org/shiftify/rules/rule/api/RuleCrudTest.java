package org.shiftify.rules.rule.api;

import org.junit.jupiter.api.Test;
import org.shiftify.rules.RulesServiceTest;

import java.sql.DriverManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RuleCrudTest extends RulesServiceTest {

    static Map<String, Object> rule(String type, String scope, UUID department, boolean hard, Map<String, Object> params) {
        var rule = new HashMap<String, Object>();
        rule.put("type", type);
        rule.put("scope", scope);
        rule.put("department_id", department);
        rule.put("hard", hard);
        rule.put("params", params);
        return rule;
    }

    @Test
    void adminsManageRulesAndManagersRead() throws Exception {
        var admin = token("admin", org);
        var created = send("POST", "/v1/rules", admin,
                rule("max_hours_per_week", "global", null, true, Map.of("hours", 38)));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        var id = body(created).path("id").asString();
        assertThat(body(created).path("params").path("hours").asInt()).isEqualTo(38);
        assertThat(body(created).path("built_in").asBoolean()).isFalse();

        var department = UUID.randomUUID();
        assertThat(send("POST", "/v1/rules", admin,
                rule("max_hours_per_week", "department", department, true, Map.of("hours", 30))).statusCode()).isEqualTo(201);
        assertThat(send("POST", "/v1/rules", admin,
                rule("max_hours_per_week", "global", null, true, Map.of("hours", 20))).statusCode()).isEqualTo(409);

        var manager = token("manager", org);
        var list = body(send("GET", "/v1/rules?department_id=" + department, manager, null));
        assertThat(list.size()).isEqualTo(2);
        assertThat(send("POST", "/v1/rules", manager,
                rule("max_hours_per_day", "global", null, true, Map.of("hours", 10))).statusCode()).isEqualTo(403);

        var replaced = send("PUT", "/v1/rules/" + id, admin,
                rule("max_hours_per_week", "global", null, true, Map.of("hours", 36)));
        assertThat(body(replaced).path("params").path("hours").asInt()).isEqualTo(36);
        assertThat(send("DELETE", "/v1/rules/" + id, admin, null).statusCode()).isEqualTo(204);
        assertThat(send("GET", "/v1/rules/" + id, manager, null).statusCode()).isEqualTo(404);
    }

    @Test
    void anotherOrganizationSeesNothing() throws Exception {
        var created = body(send("POST", "/v1/rules", token("admin", org),
                rule("max_consecutive_days", "global", null, true, Map.of("days", 5))));
        var other = token("admin", UUID.randomUUID());
        assertThat(body(send("GET", "/v1/rules", other, null)).size()).isZero();
        assertThat(send("GET", "/v1/rules/" + created.path("id").asString(), other, null).statusCode()).isEqualTo(404);
        assertThat(send("DELETE", "/v1/rules/" + created.path("id").asString(), other, null).statusCode()).isEqualTo(404);
    }

    @Test
    void invalidRulesNameTheField() throws Exception {
        var admin = token("admin", org);
        assertProblem(send("POST", "/v1/rules", admin, rule("max_cookies", "global", null, true, Map.of())),
                "type", "UNKNOWN_TYPE");
        assertProblem(send("POST", "/v1/rules", admin, rule("max_hours_per_week", "global", null, true, Map.of("hours", 500))),
                "params.hours", "INVALID_PARAMS");
        assertProblem(send("POST", "/v1/rules", admin, rule("max_hours_per_week", "department", null, true, Map.of("hours", 40))),
                "department_id", "INVALID_SCOPE");
        assertProblem(send("POST", "/v1/rules", admin, rule("respect_unavailability", "global", null, false, Map.of())),
                "hard", "MUST_BE_HARD");
        assertProblem(send("POST", "/v1/rules", admin, rule("respect_preferences", "global", null, false, Map.of())),
                "weight", "INVALID_WEIGHT");
        assertThat(send("POST", "/v1/rules", token("admin", null), rule("max_hours_per_week", "global", null, true,
                Map.of("hours", 40))).statusCode()).isEqualTo(403);
    }

    @Test
    void defaultsAreTheSlovenianBaseline() throws Exception {
        var defaults = body(send("GET", "/v1/rules/defaults", token("manager", org), null));
        assertThat(defaults.size()).isEqualTo(5);
        assertThat(defaults.get(0).path("id").asString()).isEqualTo("default:max_hours_per_week");
        assertThat(defaults.get(0).path("built_in").asBoolean()).isTrue();
    }

    @Test
    void rowLevelSecurityIsForced() throws Exception {
        try (var db = DriverManager.getConnection(DATABASE.getJdbcUrl(), "rules", "rules");
             var query = db.prepareStatement("SELECT relforcerowsecurity FROM pg_class WHERE relname = 'rules'")) {
            var row = query.executeQuery();
            assertThat(row.next()).isTrue();
            assertThat(row.getBoolean(1)).isTrue();
        }
    }

    private void assertProblem(java.net.http.HttpResponse<String> response, String field, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(body(response).path("field").asString()).isEqualTo(field);
        assertThat(body(response).path("code").asString()).isEqualTo(code);
    }
}
