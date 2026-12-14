package org.shiftify.rules.rule.domain;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * One rule of an organization. {@code departmentId == null} means global scope; a department rule overrides the
 * global rule of the same type for that department's shifts. A disabled rule switches its type off at its scope.
 */
public record Rule(String id, RuleType type, @Nullable UUID departmentId, boolean hard, BigDecimal weight,
                   Map<String, Object> params, boolean enabled) {

    public static final String DEFAULT_PREFIX = "default:";

    public Rule {
        params = Map.copyOf(params);
    }

    /** Checks hardness, weight and params; throws {@link InvalidRule}. */
    public Rule checked() {
        if (type.hardness() == RuleType.Hardness.ALWAYS_HARD && !hard) {
            throw new InvalidRule("hard", "MUST_BE_HARD", type.value() + " is always a hard rule.");
        }
        if (type.hardness() == RuleType.Hardness.ALWAYS_SOFT && hard) {
            throw new InvalidRule("hard", "MUST_BE_SOFT", type.value() + " is always a soft rule.");
        }
        if (weight.signum() < 0 || (!hard && weight.signum() == 0)) {
            throw new InvalidRule("weight", "INVALID_WEIGHT", "A soft rule needs a positive weight; weights can't be negative.");
        }
        type.checkParams(params);
        return this;
    }

    public String scope() {
        return departmentId == null ? "global" : "department";
    }

    public boolean builtIn() {
        return id.startsWith(DEFAULT_PREFIX);
    }

    public double number(String param) {
        return RuleType.numberParam(params, param);
    }
}
