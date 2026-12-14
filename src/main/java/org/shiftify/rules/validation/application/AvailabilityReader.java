package org.shiftify.rules.validation.application;

import org.shiftify.rules.validation.domain.WeeklySlot;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads employees' recurring weeks from the availability service, with the caller's token. */
public interface AvailabilityReader {
    /** @throws AvailabilityUnavailable when availability can't be read; validation is then incomplete */
    Map<UUID, List<WeeklySlot>> weeks(Collection<UUID> employeeIds, String accessToken);
}
