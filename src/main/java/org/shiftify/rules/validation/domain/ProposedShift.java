package org.shiftify.rules.validation.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** A shift of the proposed schedule; {@code departmentId == null} means organization-wide. */
public record ProposedShift(UUID id, Instant start, Instant end, @Nullable UUID departmentId) {
}
