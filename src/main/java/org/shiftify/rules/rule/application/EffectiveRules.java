package org.shiftify.rules.rule.application;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Which rule applies to a shift: the department's rule of that type, else the organization's global rule, else the
 * built-in default. If the rule found is disabled, the type is off for that shift.
 */
public final class EffectiveRules {
    private final List<Rule> rules;
    private final List<Rule> defaults;

    public EffectiveRules(List<Rule> rules, List<Rule> defaults) {
        this.rules = List.copyOf(rules);
        this.defaults = List.copyOf(defaults);
    }

    public Optional<Rule> forShift(RuleType type, @Nullable UUID departmentId) {
        if (departmentId != null) {
            var department = find(type, departmentId);
            if (department.isPresent()) {
                return enabled(department.get());
            }
        }
        var global = find(type, null);
        if (global.isPresent()) {
            return enabled(global.get());
        }
        return defaults.stream().filter(rule -> rule.type() == type).findFirst();
    }

    private Optional<Rule> find(RuleType type, @Nullable UUID departmentId) {
        return rules.stream()
                .filter(rule -> rule.type() == type && java.util.Objects.equals(rule.departmentId(), departmentId))
                .findFirst();
    }

    private static Optional<Rule> enabled(Rule rule) {
        return rule.enabled() ? Optional.of(rule) : Optional.empty();
    }
}
