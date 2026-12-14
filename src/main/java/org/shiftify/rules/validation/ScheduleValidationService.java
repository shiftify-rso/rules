package org.shiftify.rules.validation;

import org.shiftify.rules.contracts.v1.Assignment;
import org.shiftify.rules.contracts.v1.Shift;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.rules.contracts.v1.ValidateResponse;
import org.shiftify.rules.contracts.v1.Violation;
import org.shiftify.rules.rule.api.Organization;
import org.shiftify.rules.validation.availability.AvailabilityClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import io.grpc.Status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class ScheduleValidationService {
    private static final double MAX_SCHEDULED_WEEK_HOURS = 40.0;
    private static final Duration MIN_REST_BETWEEN_SHIFTS = Duration.ofHours(12);
    private static final int WEEK_MINUTES = 7 * 24 * 60;
    private final AvailabilityClient availability;

    ScheduleValidationService(AvailabilityClient availability) { this.availability = availability; }

    ValidateResponse validate(ValidateRequest request) {
        JwtAuthenticationToken authentication = jwtAuthentication();
        if (!isManager(authentication)) throw Status.PERMISSION_DENIED.withDescription("Only administrators or managers may request schedule validation.").asRuntimeException();
        UUID tokenOrg = Organization.from(authentication.getToken());
        UUID requestOrg;
        try { requestOrg = UUID.fromString(request.getOrganizationId()); }
        catch (IllegalArgumentException invalid) { throw Status.INVALID_ARGUMENT.withDescription("organization_id must be a UUID.").asRuntimeException(); }
        if (!tokenOrg.equals(requestOrg)) throw Status.PERMISSION_DENIED.withDescription("organization_id must match the access token.").asRuntimeException();
        String token = authentication.getToken().getTokenValue();

        Map<UUID, Shift> shifts = new HashMap<>();
        for (Shift shift : request.getShiftsList()) {
            UUID shiftId = parseUuid(shift.getShiftId(), "shift_id");
            Instant start = Instant.ofEpochSecond(shift.getStartsAtEpochSecond(), shift.getStartsAtNano());
            Instant end = Instant.ofEpochSecond(shift.getEndsAtEpochSecond(), shift.getEndsAtNano());
            if (!start.isBefore(end) || shift.getLocalDayOfWeek() < 1 || shift.getLocalDayOfWeek() > 7
                    || shift.getLocalStartMinute() < 0 || shift.getLocalStartMinute() > 1439 || shift.getLocalDate().isBlank()
                    || shift.getLocalEndDate().isBlank() || shift.getLocalEndMinute() < 0 || shift.getLocalEndMinute() > 1440) {
                throw Status.INVALID_ARGUMENT.withDescription("Shift times and local calendar fields are invalid.").asRuntimeException();
            }
            LocalDate startDate = parseDate(shift.getLocalDate());
            LocalDate endDate = parseDate(shift.getLocalEndDate());
            if (startDate.getDayOfWeek().getValue() != shift.getLocalDayOfWeek()
                    || ChronoUnit.DAYS.between(startDate, endDate) < 0
                    || ChronoUnit.DAYS.between(startDate, endDate) > 1
                    || (ChronoUnit.DAYS.between(startDate, endDate) == 1 && shift.getLocalEndMinute() > shift.getLocalStartMinute())
                    || (startDate.equals(endDate) && shift.getLocalEndMinute() <= shift.getLocalStartMinute())) {
                throw Status.INVALID_ARGUMENT.withDescription("Shift local dates and times are inconsistent.").asRuntimeException();
            }
            if (shifts.put(shiftId, shift) != null) throw Status.INVALID_ARGUMENT.withDescription("Duplicate shift_id.").asRuntimeException();
        }

        Map<UUID, List<Shift>> assignedShifts = new HashMap<>();
        Map<UUID, Set<UUID>> employeeShiftIds = new HashMap<>();
        for (Assignment assignment : request.getAssignmentsList()) {
            UUID employeeId = parseUuid(assignment.getEmployeeId(), "employee_id");
            UUID shiftId = parseUuid(assignment.getShiftId(), "shift_id");
            Shift shift = shifts.get(shiftId);
            if (shift == null) throw Status.INVALID_ARGUMENT.withDescription("An assignment references a missing shift.").asRuntimeException();
            if (!employeeShiftIds.computeIfAbsent(employeeId, ignored -> new HashSet<>()).add(shiftId)) continue;
            assignedShifts.computeIfAbsent(employeeId, ignored -> new ArrayList<>()).add(shift);
        }

        List<Violation> violations = new ArrayList<>();
        assignedShifts.forEach((employeeId, employeeShifts) -> {
            checkWeeklyHours(employeeId, employeeShifts, violations);
            checkRest(employeeId, employeeShifts, violations);
            checkWeeklyRest(employeeId, employeeShifts, violations);
        });

        Map<UUID, AvailabilityClient.WeeklyAvailability> availabilities = new HashMap<>();
        for (UUID employeeId : assignedShifts.keySet()) {
            try {
                availabilities.put(employeeId, availability.get(employeeId, token));
            } catch (RuntimeException unavailable) {
                throw Status.UNAVAILABLE.withDescription("Employee availability could not be loaded; validation is incomplete.").withCause(unavailable).asRuntimeException();
            }
        }
        for (Assignment assignment : request.getAssignmentsList()) {
            UUID employeeId = parseUuid(assignment.getEmployeeId(), "employee_id");
            UUID shiftId = parseUuid(assignment.getShiftId(), "shift_id");
            Shift shift = shifts.get(shiftId);
            AvailabilityClient.WeeklyAvailability weekly = availabilities.get(employeeId);
            if (weekly != null) checkAvailability(employeeId, shift, weekly, violations);
        }

        return ValidateResponse.newBuilder().addAllViolations(violations)
                .setCanPublish(violations.stream().noneMatch(Violation::getHard)).build();
    }

    private static void checkWeeklyHours(UUID employeeId, List<Shift> shifts, List<Violation> violations) {
        Map<LocalDate, Double> hoursByWeek = new HashMap<>();
        Map<LocalDate, String> lastShiftByWeek = new HashMap<>();
        for (Shift shift : shifts) {
            LocalDate date = parseDate(shift.getLocalDate());
            LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            Duration duration = duration(shift);
            hoursByWeek.merge(monday, duration.toMillis() / 3_600_000.0, Double::sum);
            lastShiftByWeek.put(monday, shift.getShiftId());
        }
        hoursByWeek.forEach((week, hours) -> {
            if (hours > MAX_SCHEDULED_WEEK_HOURS) {
                violations.add(violation("law.si.zdr1.full_time_week", true, employeeId, lastShiftByWeek.get(week),
                        "Scheduled " + String.format(java.util.Locale.ROOT, "%.1f", hours) + " hours in the week starting " + week + "; this first slice supports a 40-hour regular week and has no overtime approval flow.", "LEGAL"));
            }
        });
    }

    private static void checkRest(UUID employeeId, List<Shift> shifts, List<Violation> violations) {
        List<Shift> ordered = shifts.stream().sorted(Comparator.comparing(ScheduleValidationService::start)).toList();
        Instant furthestEnd = null;
        for (Shift next : ordered) {
            if (furthestEnd != null) {
                Duration rest = Duration.between(furthestEnd, start(next));
                if (rest.isNegative()) {
                violations.add(violation("law.si.zdr1.overlapping_shifts", true, employeeId, next.getShiftId(),
                        "This employee has overlapping shifts.", "LEGAL"));
                } else if (rest.compareTo(MIN_REST_BETWEEN_SHIFTS) < 0) {
                violations.add(violation("law.si.zdr1.daily_rest", true, employeeId, next.getShiftId(),
                        "Only " + String.format(java.util.Locale.ROOT, "%.1f", rest.toMillis() / 3_600_000.0) + " hours of rest follow the previous shift; the ordinary employee baseline is 12 hours.", "LEGAL"));
                }
            }
            if (furthestEnd == null || end(next).isAfter(furthestEnd)) furthestEnd = end(next);
        }
    }

    private static void checkWeeklyRest(UUID employeeId, List<Shift> shifts, List<Violation> violations) {
        if (shifts.isEmpty()) return;
        LocalDate first = shifts.stream().map(shift -> parseDate(shift.getLocalDate())).min(LocalDate::compareTo).orElseThrow();
        LocalDate last = shifts.stream().map(shift -> parseDate(shift.getLocalEndDate())).max(LocalDate::compareTo).orElseThrow();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            Instant windowStart = day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
            Instant windowEnd = day.plusDays(7).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
            List<Shift> inWindow = shifts.stream().filter(shift -> end(shift).isAfter(windowStart) && start(shift).isBefore(windowEnd))
                    .sorted(Comparator.comparing(ScheduleValidationService::start)).toList();
            Instant cursor = windowStart;
            long longestSeconds = 0;
            for (Shift shift : inWindow) {
                Instant shiftStart = start(shift).isBefore(windowStart) ? windowStart : start(shift);
                longestSeconds = Math.max(longestSeconds, Duration.between(cursor, shiftStart).getSeconds());
                if (end(shift).isAfter(cursor)) cursor = end(shift);
            }
            longestSeconds = Math.max(longestSeconds, Duration.between(cursor, windowEnd).getSeconds());
            if (longestSeconds < Duration.ofHours(24).toSeconds()) {
                violations.add(violation("law.si.zdr1.weekly_rest", true, employeeId, inWindow.isEmpty() ? shifts.getFirst().getShiftId() : inWindow.getFirst().getShiftId(),
                        "This rolling seven-day window contains only " + String.format(java.util.Locale.ROOT, "%.1f", longestSeconds / 3600.0)
                                + " continuous hours of weekly rest; the initial check requires 24 hours.", "LEGAL"));
                break;
            }
        }
    }

    private static void checkAvailability(UUID employeeId, Shift shift, AvailabilityClient.WeeklyAvailability weekly,
                                          List<Violation> violations) {
        LocalDate localStart = parseDate(shift.getLocalDate());
        LocalDate localEnd = parseDate(shift.getLocalEndDate());
        long startMinute = (localStart.getDayOfWeek().getValue() - 1L) * 1440 + shift.getLocalStartMinute();
        long endMinute = (localStart.getDayOfWeek().getValue() - 1L + ChronoUnit.DAYS.between(localStart, localEnd)) * 1440L
                + shift.getLocalEndMinute();
        Set<String> emitted = new HashSet<>();
        for (AvailabilityClient.Slot slot : weekly.slots()) {
            if (slot.kind() == null || (!slot.kind().equals("unavailable") && !slot.kind().equals("prefer_not"))) continue;
            int day = weekday(slot.day());
            int slotStart = minute(slot.start());
            int slotEnd = minute(slot.end());
            long weeklyStart = (day - 1L) * 1440 + slotStart;
            boolean overlaps = false;
            for (int cycle = -2; cycle <= 2 && !overlaps; cycle++) {
                long candidateStart = weeklyStart + (long) cycle * WEEK_MINUTES;
                long candidateEnd = candidateStart + (slotEnd - slotStart);
                overlaps = startMinute < candidateEnd && candidateStart < endMinute;
            }
            if (overlaps && emitted.add(slot.kind())) {
                boolean hard = slot.kind().equals("unavailable");
                String detail = hard ? "The shift overlaps this employee's unavailable weekly time." : "The shift overlaps this employee's prefer-not weekly time.";
                violations.add(violation("availability." + slot.kind(), hard, employeeId, shift.getShiftId(), detail, "AVAILABILITY"));
            }
        }
    }

    private static Violation violation(String ruleId, boolean hard, UUID employeeId, String shiftId, String message, String source) {
        return Violation.newBuilder().setRuleId(ruleId).setHard(hard).setEmployeeId(employeeId.toString())
                .setShiftId(shiftId).setMessage(message).setSource(source).build();
    }
    private static Duration duration(Shift shift) { return Duration.between(start(shift), end(shift)); }
    private static Instant start(Shift shift) { return Instant.ofEpochSecond(shift.getStartsAtEpochSecond(), shift.getStartsAtNano()); }
    private static Instant end(Shift shift) { return Instant.ofEpochSecond(shift.getEndsAtEpochSecond(), shift.getEndsAtNano()); }
    private static UUID parseUuid(String value, String field) {
        try { return UUID.fromString(value); } catch (IllegalArgumentException bad) { throw Status.INVALID_ARGUMENT.withDescription(field + " must be a UUID.").asRuntimeException(); }
    }
    private static LocalDate parseDate(String value) {
        try { return LocalDate.parse(value); } catch (RuntimeException bad) { throw Status.INVALID_ARGUMENT.withDescription("local_date must be an ISO date.").asRuntimeException(); }
    }
    private static int weekday(String value) {
        try { return DayOfWeek.valueOf(value.toUpperCase(java.util.Locale.ROOT)).getValue(); }
        catch (RuntimeException bad) { throw Status.UNAVAILABLE.withDescription("Availability returned an unknown weekday.").asRuntimeException(); }
    }
    private static int minute(String value) {
        try {
            if ("24:00".equals(value)) return 1440;
            return LocalTime.parse(value, DateTimeFormatter.ofPattern("HH:mm")).getHour() * 60
                    + LocalTime.parse(value, DateTimeFormatter.ofPattern("HH:mm")).getMinute();
        } catch (RuntimeException bad) { throw Status.UNAVAILABLE.withDescription("Availability returned an invalid time.").asRuntimeException(); }
    }
    private static boolean isManager(JwtAuthenticationToken authentication) {
        Object value = authentication.getToken().getClaims().get("realm_access");
        return value instanceof Map<?, ?> access && access.get("roles") instanceof java.util.Collection<?> roles
                && (roles.contains("admin") || roles.contains("manager"));
    }

    private static JwtAuthenticationToken jwtAuthentication() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) return jwt;
        throw Status.UNAUTHENTICATED.withDescription("A valid user access token is required.").asRuntimeException();
    }
}
