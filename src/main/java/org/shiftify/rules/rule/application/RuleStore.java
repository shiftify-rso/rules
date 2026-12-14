package org.shiftify.rules.rule.application;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.Rule;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RuleStore {
    /** Rules of the organization; with a department, its rules plus the global ones. */
    List<Rule> list(UUID orgId, @Nullable UUID departmentId);

    Optional<Rule> find(UUID orgId, UUID id);

    /** @throws RuleExists when the organization already has a rule of this type at this scope */
    void insert(UUID orgId, UUID id, Rule rule);

    /** @return false when there is no such rule */
    boolean update(UUID orgId, UUID id, Rule rule);

    boolean delete(UUID orgId, UUID id);
}
