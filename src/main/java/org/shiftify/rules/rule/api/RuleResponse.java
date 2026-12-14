package org.shiftify.rules.rule.api;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.Rule;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

record RuleResponse(String id, String type, String scope, @Nullable UUID departmentId, boolean hard, BigDecimal weight,
                    Map<String, Object> params, boolean enabled, boolean builtIn) {

    static RuleResponse of(Rule rule) {
        return new RuleResponse(rule.id(), rule.type().value(), rule.scope(), rule.departmentId(), rule.hard(),
                rule.weight(), rule.params(), rule.enabled(), rule.builtIn());
    }
}
