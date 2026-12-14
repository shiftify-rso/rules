package org.shiftify.rules.validation.domain;

import org.shiftify.rules.rule.domain.RuleType;

import java.util.UUID;

public record Violation(String ruleId, RuleType type, boolean hard, UUID employeeId, UUID shiftId, String message) {
}
