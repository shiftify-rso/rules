package org.shiftify.rules.validation.domain;

import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;

/**
 * Evaluates the effective rules of general SPEC §3 on a proposal. Pure: no I/O, so it's tested directly.
 *
 * <p>Days and weeks are local to the proposal's time zone; a shift counts on the day it starts. When an employee's
 * shifts fall under different rules (department overrides), the strictest one applies to their totals.
 */
public final class Validator {
    private static final Comparator<ProposedShift> BY_START =
            Comparator.comparing(ProposedShift::start).thenComparing(ProposedShift::id);

    private Validator() {
    }

    /** Whether any assigned shift is under an availability rule, i.e. whether availability must be loaded. */
    public static boolean needsAvailability(Proposal proposal, RuleLookup rules) {
        var shifts = proposal.shiftsById();
        return proposal.assignments().stream().map(assignment -> shifts.get(assignment.shiftId())).anyMatch(shift ->
                rules.forShift(RuleType.RESPECT_UNAVAILABILITY, shift.departmentId()).isPresent()
                        || rules.forShift(RuleType.RESPECT_PREFERENCES, shift.departmentId()).isPresent());
    }

    public static List<Violation> validate(Proposal proposal, RuleLookup rules,
                                           Map<UUID, List<WeeklySlot>> availability) {
        var shifts = proposal.shiftsById();
        var byEmployee = new LinkedHashMap<UUID, List<ProposedShift>>();
        for (var assignment : proposal.assignments()) {
            var own = byEmployee.computeIfAbsent(assignment.employeeId(), id -> new ArrayList<>());
            var shift = shifts.get(assignment.shiftId());
            if (!own.contains(shift)) {
                own.add(shift);
            }
        }
        var violations = new ArrayList<Violation>();
        byEmployee.forEach((employee, own) -> {
            own.sort(BY_START);
            var check = new EmployeeCheck(employee, own, proposal.zone(), rules, violations);
            check.hoursPerDay();
            check.hoursPerWeek();
            check.restBetweenShifts();
            check.consecutiveDays();
            check.availability(availability.getOrDefault(employee, List.of()));
        });
        return violations;
    }

    private record EmployeeCheck(UUID employee, List<ProposedShift> shifts, ZoneId zone, RuleLookup rules,
                                 List<Violation> violations) {

        void hoursPerDay() {
            totals(RuleType.MAX_HOURS_PER_DAY, this::day, (day, hours, limit) ->
                    hours(hours) + " h on " + date(day) + " exceeds " + amount(limit) + " h a day");
        }

        void hoursPerWeek() {
            totals(RuleType.MAX_HOURS_PER_WEEK,
                    shift -> day(shift).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
                    (monday, hours, limit) -> hours(hours) + " h in the week of " + date(monday) + " exceeds "
                            + amount(limit) + " h");
        }

        void restBetweenShifts() {
            Instant latestEnd = null;
            for (var shift : shifts) {
                var rule = rules.forShift(RuleType.MIN_REST_BETWEEN_SHIFTS, shift.departmentId());
                if (latestEnd != null && rule.isPresent()) {
                    var rest = Duration.between(latestEnd, shift.start());
                    var needed = rule.get().number("hours");
                    if (rest.isNegative()) {
                        add(rule.get(), shift, "overlaps another shift of the same employee");
                    } else if (rest.toMillis() < needed * 3_600_000) {
                        add(rule.get(), shift, "only " + hours(rest.toMillis() / 3_600_000.0)
                                + " h of rest before this shift; at least " + amount(needed) + " h needed");
                    }
                }
                if (latestEnd == null || shift.end().isAfter(latestEnd)) {
                    latestEnd = shift.end();
                }
            }
        }

        void consecutiveDays() {
            var rule = strictest(RuleType.MAX_CONSECUTIVE_DAYS, shifts, "days");
            if (rule.isEmpty()) {
                return;
            }
            var allowed = (long) rule.get().number("days");
            var firstShiftOfDay = new TreeMap<LocalDate, ProposedShift>();
            shifts.forEach(shift -> firstShiftOfDay.putIfAbsent(day(shift), shift));
            LocalDate previous = null;
            var run = 0L;
            for (var day : firstShiftOfDay.entrySet()) {
                run = previous != null && previous.plusDays(1).equals(day.getKey()) ? run + 1 : 1;
                previous = day.getKey();
                if (run == allowed + 1) {
                    add(rule.get(), day.getValue(), run + " days in a row up to " + date(day.getKey())
                            + "; at most " + allowed + " allowed");
                }
            }
        }

        void availability(List<WeeklySlot> week) {
            for (var shift : shifts) {
                rules.forShift(RuleType.RESPECT_UNAVAILABILITY, shift.departmentId()).ifPresent(rule ->
                        overlapping(shift, week, WeeklySlot.Kind.UNAVAILABLE).ifPresent(slot -> add(rule, shift,
                                "overlaps time the employee marked unavailable (" + slot.describe() + ")")));
                rules.forShift(RuleType.RESPECT_PREFERENCES, shift.departmentId()).ifPresent(rule ->
                        overlapping(shift, week, WeeklySlot.Kind.PREFER_NOT).ifPresent(slot -> add(rule, shift,
                                "overlaps time the employee would rather not work (" + slot.describe() + ")")));
            }
        }

        /** Sums hours per group (day or week) and reports groups over the strictest applicable limit. */
        private void totals(RuleType type, Function<ProposedShift, LocalDate> group, Message message) {
            var groups = new TreeMap<LocalDate, List<ProposedShift>>();
            shifts.forEach(shift -> groups.computeIfAbsent(group.apply(shift), key -> new ArrayList<>()).add(shift));
            groups.forEach((key, members) -> strictest(type, members, "hours").ifPresent(rule -> {
                var hours = members.stream().mapToLong(shift -> Duration.between(shift.start(), shift.end()).toMillis())
                        .sum() / 3_600_000.0;
                var limit = rule.number("hours");
                if (hours > limit + 1e-9) {
                    add(rule, members.getLast(), message.text(key, hours, limit));
                }
            }));
        }

        private Optional<Rule> strictest(RuleType type, List<ProposedShift> members, String param) {
            return members.stream().map(shift -> rules.forShift(type, shift.departmentId()))
                    .flatMap(Optional::stream)
                    .min(Comparator.comparingDouble(rule -> rule.number(param)));
        }

        private Optional<WeeklySlot> overlapping(ProposedShift shift, List<WeeklySlot> week, WeeklySlot.Kind kind) {
            var first = day(shift).minusDays(1);
            var last = shift.end().atZone(zone).toLocalDate();
            for (var date = first; !date.isAfter(last); date = date.plusDays(1)) {
                for (var slot : week) {
                    if (slot.kind() != kind || slot.day() != date.getDayOfWeek()) {
                        continue;
                    }
                    var from = at(date, slot.startMinute());
                    var to = at(date, slot.endMinute());
                    if (from.isBefore(shift.end()) && shift.start().isBefore(to)) {
                        return Optional.of(slot);
                    }
                }
            }
            return Optional.empty();
        }

        private Instant at(LocalDate date, int minute) {
            return date.plusDays(minute / 1440).atTime(LocalTime.ofSecondOfDay((minute % 1440) * 60L))
                    .atZone(zone).toInstant();
        }

        private LocalDate day(ProposedShift shift) {
            return shift.start().atZone(zone).toLocalDate();
        }

        private void add(Rule rule, ProposedShift shift, String message) {
            violations.add(new Violation(rule.id(), rule.type(), rule.hard(), employee, shift.id(), message));
        }
    }

    @FunctionalInterface
    private interface Message {
        String text(LocalDate key, double hours, double limit);
    }

    static String hours(double hours) {
        return String.format(Locale.ROOT, "%.1f", hours);
    }

    /** A limit as configured: "40", or "7.5". */
    static String amount(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : hours(value);
    }

    static String date(LocalDate date) {
        return date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + date;
    }
}
