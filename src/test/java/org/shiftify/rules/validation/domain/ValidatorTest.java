package org.shiftify.rules.validation.domain;

import org.junit.jupiter.api.Test;
import org.shiftify.rules.rule.application.EffectiveRules;
import org.shiftify.rules.rule.domain.Rule;
import org.shiftify.rules.rule.domain.RuleType;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ValidatorTest {
    static final ZoneId ZONE = ZoneId.of("Europe/Ljubljana");
    static final UUID ANA = UUID.randomUUID();
    static final UUID KITCHEN = UUID.randomUUID();
    static final UUID POSITION = UUID.randomUUID();

    final List<ProposedShift> shifts = new ArrayList<>();
    final List<ProposedAssignment> assignments = new ArrayList<>();

    static Rule rule(RuleType type, boolean hard, Map<String, Object> params) {
        return new Rule("default:" + type.value(), type, null, hard, hard ? BigDecimal.ZERO : BigDecimal.ONE, params, true);
    }

    static final List<Rule> BASELINE = List.of(
            rule(RuleType.MAX_HOURS_PER_WEEK, true, Map.of("hours", 40)),
            rule(RuleType.MIN_REST_BETWEEN_SHIFTS, true, Map.of("hours", 12)),
            rule(RuleType.MAX_CONSECUTIVE_DAYS, true, Map.of("days", 6)),
            rule(RuleType.RESPECT_UNAVAILABILITY, true, Map.of()),
            rule(RuleType.RESPECT_PREFERENCES, false, Map.of()));

    /** Assigns Ana to a shift from {@code start} lasting {@code hours} (local time). */
    ProposedShift work(String start, int hours) {
        return work(start, hours, null);
    }

    ProposedShift work(String start, int hours, UUID department) {
        var from = LocalDateTime.parse(start).atZone(ZONE);
        var shift = new ProposedShift(UUID.randomUUID(), from.toInstant(), from.plusHours(hours).toInstant(), department);
        shifts.add(shift);
        assignments.add(new ProposedAssignment(ANA, shift.id(), POSITION));
        return shift;
    }

    List<Violation> validate(List<Rule> orgRules, Map<UUID, List<WeeklySlot>> availability) {
        return Validator.validate(new Proposal(ZONE, shifts, assignments),
                new EffectiveRules(orgRules, BASELINE)::forShift, availability);
    }

    List<Violation> validate() {
        return validate(List.of(), Map.of());
    }

    @Test
    void aNormalWeekIsClean() {
        for (int day = 14; day <= 18; day++) {
            work("2026-12-%dT08:00".formatted(day), 8);
        }
        assertThat(validate()).isEmpty();
    }

    @Test
    void moreThanFortyHoursAWeekIsHard() {
        for (int day = 14; day <= 18; day++) {
            work("2026-12-%dT08:00".formatted(day), 9);
        }
        var violations = validate();
        assertThat(violations).singleElement().satisfies(violation -> {
            assertThat(violation.type()).isEqualTo(RuleType.MAX_HOURS_PER_WEEK);
            assertThat(violation.hard()).isTrue();
            assertThat(violation.ruleId()).isEqualTo("default:max_hours_per_week");
            assertThat(violation.shiftId()).isEqualTo(shifts.getLast().id());
            assertThat(violation.message()).isEqualTo("45.0 h in the week of Mon 2026-12-14 exceeds 40 h");
        });
    }

    @Test
    void weeksRunMondayToSundayInTheOrganizationsZone() {
        // Mon–Sun: 40 h in the first week, then Monday starts a new one.
        work("2026-12-14T08:00", 10);
        work("2026-12-15T08:00", 10);
        work("2026-12-16T08:00", 10);
        work("2026-12-20T08:00", 10);
        work("2026-12-21T08:00", 10);
        assertThat(validate()).isEmpty();
    }

    @Test
    void tooLittleRestOrOverlapIsHard() {
        work("2026-12-14T14:00", 8); // ends 22:00
        var early = work("2026-12-15T06:00", 8); // 8 h later
        var overlapping = work("2026-12-15T10:00", 2);
        var violations = validate();
        assertThat(violations).extracting(Violation::shiftId).containsExactly(early.id(), overlapping.id());
        assertThat(violations.getFirst().message()).isEqualTo("only 8.0 h of rest before this shift; at least 12 h needed");
        assertThat(violations.getLast().message()).isEqualTo("overlaps another shift of the same employee");
    }

    @Test
    void aSeventhDayInARowIsHardOnce() {
        for (int day = 14; day <= 21; day++) {
            work("2026-12-%dT08:00".formatted(day), 4);
        }
        var violations = validate();
        assertThat(violations).singleElement().satisfies(violation -> {
            assertThat(violation.type()).isEqualTo(RuleType.MAX_CONSECUTIVE_DAYS);
            assertThat(violation.message()).isEqualTo("7 days in a row up to Sun 2026-12-20; at most 6 allowed");
        });
    }

    @Test
    void anOvernightShiftCountsOnItsStartDay() {
        var night = work("2026-12-14T22:00", 8);
        assertThat(validate(List.of(rule(RuleType.MAX_HOURS_PER_DAY, true, Map.of("hours", 7))), Map.of()))
                .singleElement().satisfies(violation -> {
                    assertThat(violation.shiftId()).isEqualTo(night.id());
                    assertThat(violation.message()).isEqualTo("8.0 h on Mon 2026-12-14 exceeds 7 h a day");
                });
    }

    @Test
    void unavailableIsHardAndPreferNotIsSoft() {
        var monday = work("2026-12-14T10:00", 4);
        var friday = work("2026-12-18T20:00", 6); // into Saturday 02:00
        var week = Map.of(ANA, List.of(
                new WeeklySlot(DayOfWeek.MONDAY, 8 * 60, 12 * 60, WeeklySlot.Kind.UNAVAILABLE),
                new WeeklySlot(DayOfWeek.SATURDAY, 0, 3 * 60, WeeklySlot.Kind.PREFER_NOT),
                new WeeklySlot(DayOfWeek.TUESDAY, 0, 1440, WeeklySlot.Kind.PREFER)));
        var violations = validate(List.of(), week);
        assertThat(violations).hasSize(2);
        assertThat(violations.get(0)).satisfies(violation -> {
            assertThat(violation.shiftId()).isEqualTo(monday.id());
            assertThat(violation.hard()).isTrue();
            assertThat(violation.message()).isEqualTo("overlaps time the employee marked unavailable (Monday 08:00–12:00)");
        });
        assertThat(violations.get(1)).satisfies(violation -> {
            assertThat(violation.shiftId()).isEqualTo(friday.id());
            assertThat(violation.hard()).isFalse();
        });
    }

    @Test
    void aDepartmentRuleOverridesTheGlobalOneForItsShiftsOnly() {
        var stricter = new Rule(UUID.randomUUID().toString(), RuleType.MAX_HOURS_PER_DAY, KITCHEN, true,
                BigDecimal.ZERO, Map.of("hours", 6), true);
        var global = new Rule(UUID.randomUUID().toString(), RuleType.MAX_HOURS_PER_DAY, null, true,
                BigDecimal.ZERO, Map.of("hours", 10), true);
        work("2026-12-14T08:00", 8);
        var kitchen = work("2026-12-16T08:00", 8, KITCHEN);
        assertThat(validate(List.of(stricter, global), Map.of())).singleElement()
                .satisfies(violation -> {
                    assertThat(violation.shiftId()).isEqualTo(kitchen.id());
                    assertThat(violation.ruleId()).isEqualTo(stricter.id());
                });
    }

    @Test
    void aDisabledRuleSwitchesTheDefaultOff() {
        for (int day = 14; day <= 18; day++) {
            work("2026-12-%dT08:00".formatted(day), 10);
        }
        var off = new Rule(UUID.randomUUID().toString(), RuleType.MAX_HOURS_PER_WEEK, null, true, BigDecimal.ZERO,
                Map.of("hours", 40), false);
        assertThat(validate(List.of(off), Map.of())).isEmpty();
    }

    @Test
    void availabilityIsNeededOnlyWhenAnAvailabilityRuleApplies() {
        work("2026-12-14T08:00", 8);
        var proposal = new Proposal(ZONE, shifts, assignments);
        assertThat(Validator.needsAvailability(proposal, new EffectiveRules(List.of(), BASELINE)::forShift)).isTrue();
        var off = List.of(
                new Rule(UUID.randomUUID().toString(), RuleType.RESPECT_UNAVAILABILITY, null, true, BigDecimal.ZERO, Map.of(), false),
                new Rule(UUID.randomUUID().toString(), RuleType.RESPECT_PREFERENCES, null, false, BigDecimal.ONE, Map.of(), false));
        assertThat(Validator.needsAvailability(proposal, new EffectiveRules(off, BASELINE)::forShift)).isFalse();
    }
}
