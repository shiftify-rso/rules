package org.shiftify.rules.rule.application;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.Rule;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class RuleService {
    private final RuleStore rules;
    private final List<Rule> defaults;

    RuleService(RuleStore rules, RuleDefaults defaults) {
        this.rules = rules;
        this.defaults = defaults.rules();
    }

    @Transactional(readOnly = true)
    public List<Rule> list(UUID orgId, @Nullable UUID departmentId) {
        return rules.list(orgId, departmentId);
    }

    @Transactional(readOnly = true)
    public Rule get(UUID orgId, UUID id) {
        return rules.find(orgId, id).orElseThrow(RuleNotFound::new);
    }

    @Transactional
    public Rule create(UUID orgId, Rule rule) {
        var id = UUID.randomUUID();
        rules.insert(orgId, id, rule.checked());
        return get(orgId, id);
    }

    @Transactional
    public Rule replace(UUID orgId, UUID id, Rule rule) {
        if (!rules.update(orgId, id, rule.checked())) {
            throw new RuleNotFound();
        }
        return get(orgId, id);
    }

    @Transactional
    public void delete(UUID orgId, UUID id) {
        if (!rules.delete(orgId, id)) {
            throw new RuleNotFound();
        }
    }

    /** The built-in defaults, for showing what applies when an organization has no rule of a type. */
    public List<Rule> defaults() {
        return defaults;
    }

    @Transactional(readOnly = true)
    public EffectiveRules effective(UUID orgId) {
        return new EffectiveRules(rules.list(orgId, null), defaults);
    }
}
