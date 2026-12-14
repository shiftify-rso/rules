package org.shiftify.rules.rule.api;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.InvalidRule;
import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

record RuleRequest(@Nullable String type, @Nullable String scope, @Nullable UUID departmentId, @Nullable Boolean hard,
                   @Nullable BigDecimal weight, @Nullable Map<String, Object> params, @Nullable Boolean enabled) {

    Rule toRule() {
        var ruleType = RuleType.parse(type)
                .orElseThrow(() -> new InvalidRule("type", "UNKNOWN_TYPE", "Unknown rule type; see the API's RuleType."));
        if (!"global".equals(scope) && !"department".equals(scope)) {
            throw new InvalidRule("scope", "INVALID_SCOPE", "scope must be global or department.");
        }
        if ("global".equals(scope) != (departmentId == null)) {
            throw new InvalidRule("department_id", "INVALID_SCOPE",
                    "department_id is required for department scope and not allowed for global scope.");
        }
        if (hard == null) {
            throw new InvalidRule("hard", "HARD_REQUIRED", "hard is required.");
        }
        return new Rule("", ruleType, departmentId, hard, weight == null ? BigDecimal.ZERO : weight,
                params == null ? Map.of() : params, enabled == null || enabled);
    }
}
