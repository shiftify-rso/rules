package org.shiftify.rules.validation.domain;

import java.util.UUID;

public record ProposedAssignment(UUID employeeId, UUID shiftId, UUID positionId) {
}
