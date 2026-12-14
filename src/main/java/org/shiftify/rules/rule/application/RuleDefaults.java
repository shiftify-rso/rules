package org.shiftify.rules.rule.application;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Rules every organization starts with (config {@code rules.defaults}). An organization's own global rule of the
 * same type replaces the default, and a disabled one switches it off. The shipped set is the Slovenian baseline for
 * ordinary employees (ZDR-1, see README).
 */
@ConfigurationProperties("rules")
public record RuleDefaults(List<Entry> defaults) {

    public RuleDefaults {
        defaults = defaults == null ? List.of() : List.copyOf(defaults);
    }

    public record Entry(String type, boolean hard, @Nullable BigDecimal weight, @Nullable Map<String, Object> params) {
    }

    /** The defaults as rules, checked like an admin's rules, so a bad config fails at startup. */
    public List<Rule> rules() {
        return defaults.stream().map(entry -> {
            var type = RuleType.parse(entry.type())
                    .orElseThrow(() -> new IllegalStateException("Unknown default rule type " + entry.type()));
            return new Rule(Rule.DEFAULT_PREFIX + type.value(), type, null, entry.hard(),
                    entry.weight() == null ? BigDecimal.ZERO : entry.weight(),
                    entry.params() == null ? Map.of() : entry.params(), true).checked();
        }).toList();
    }
}
