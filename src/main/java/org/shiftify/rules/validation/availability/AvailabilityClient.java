package org.shiftify.rules.validation.availability;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.shiftify.rules.validation.application.AvailabilityReader;
import org.shiftify.rules.validation.application.AvailabilityUnavailable;
import org.shiftify.rules.validation.domain.WeeklySlot;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Reads weeks with availability's batch endpoint ({@code GET /v1/availability/employees?ids=…}, up to 100 ids per
 * call), forwarding the caller's token. Retry, circuit breaker and bulkhead: {@code resilience4j.*.availability}.
 */
public class AvailabilityClient implements AvailabilityReader {
    static final String AVAILABILITY = "availability";
    private static final int BATCH = 100;

    private final RestClient rest;

    AvailabilityClient(RestClient rest) {
        this.rest = rest;
    }

    @Override
    @Retry(name = AVAILABILITY)
    @CircuitBreaker(name = AVAILABILITY)
    @Bulkhead(name = AVAILABILITY)
    public Map<UUID, List<WeeklySlot>> weeks(Collection<UUID> employeeIds, String accessToken) {
        var ids = List.copyOf(employeeIds);
        var weeks = new HashMap<UUID, List<WeeklySlot>>();
        for (int from = 0; from < ids.size(); from += BATCH) {
            var chunk = ids.subList(from, Math.min(ids.size(), from + BATCH));
            Batch batch;
            try {
                batch = rest.get()
                        .uri(uri -> uri.path("/v1/availability/employees")
                                .queryParam("ids", String.join(",", chunk.stream().map(UUID::toString).toList()))
                                .build())
                        .headers(headers -> headers.setBearerAuth(accessToken))
                        .retrieve()
                        .body(Batch.class);
            } catch (RestClientException failed) {
                throw new AvailabilityUnavailable("Employee availability could not be read.", failed);
            }
            if (batch == null || batch.employees() == null) {
                throw new AvailabilityUnavailable("Availability answered without employees.", null);
            }
            for (var week : batch.employees()) {
                weeks.put(week.employeeId(), slots(week));
            }
        }
        return weeks;
    }

    private static List<WeeklySlot> slots(Week week) {
        var slots = new ArrayList<WeeklySlot>();
        for (var slot : week.slots() == null ? List.<SlotBody>of() : week.slots()) {
            try {
                slots.add(new WeeklySlot(DayOfWeek.valueOf(slot.day().toUpperCase(Locale.ROOT)), minute(slot.start()),
                        minute(slot.end()), WeeklySlot.Kind.valueOf(slot.kind().toUpperCase(Locale.ROOT))));
            } catch (RuntimeException unreadable) {
                throw new AvailabilityUnavailable("Availability answered a slot this service can't read.", unreadable);
            }
        }
        return slots;
    }

    private static int minute(String clock) {
        var parts = clock.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }

    record Batch(List<Week> employees) {
    }

    record Week(UUID employeeId, List<SlotBody> slots) {
    }

    record SlotBody(String day, String start, String end, String kind) {
    }
}
