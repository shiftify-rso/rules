package org.shiftify.rules.validation.domain;

import org.jspecify.annotations.Nullable;
import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;

import java.util.Optional;
import java.util.UUID;

/** The rule of a type that applies to a shift of a department (null: organization-wide), if the type is on. */
@FunctionalInterface
public interface RuleLookup {
    Optional<Rule> forShift(RuleType type, @Nullable UUID departmentId);
}
