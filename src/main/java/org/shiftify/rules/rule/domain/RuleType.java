package org.shiftify.rules.rule.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The rule types of general SPEC §3, with the params each one takes. */
public enum RuleType {
    MAX_HOURS_PER_DAY(Hardness.EITHER, true),
    MAX_HOURS_PER_WEEK(Hardness.EITHER, true),
    MIN_REST_BETWEEN_SHIFTS(Hardness.EITHER, true),
    MAX_CONSECUTIVE_DAYS(Hardness.EITHER, true),
    MIN_SENIORITY_COUNT(Hardness.EITHER, false),
    MAX_SENIORITY_COUNT(Hardness.EITHER, false),
    REQUIRED_SKILLS(Hardness.ALWAYS_HARD, false),
    RESPECT_UNAVAILABILITY(Hardness.ALWAYS_HARD, true),
    RESPECT_PREFERENCES(Hardness.ALWAYS_SOFT, true),
    CONTRACT_HOURS_TARGET(Hardness.ALWAYS_SOFT, false),
    FAIR_DISTRIBUTION(Hardness.ALWAYS_SOFT, false);

    public enum Hardness { EITHER, ALWAYS_HARD, ALWAYS_SOFT }

    private static final java.util.List<String> SENIORITY = java.util.List.of("intern", "junior", "mid", "senior");

    private final Hardness hardness;
    private final boolean validated;

    RuleType(Hardness hardness, boolean validated) {
        this.hardness = hardness;
        this.validated = validated;
    }

    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Hardness hardness() {
        return hardness;
    }

    /**
     * Whether Validate evaluates this type yet. The others are stored, but need staff data (skills, seniority,
     * contract hours) or are solver objectives (fair distribution).
     */
    public boolean validated() {
        return validated;
    }

    public static Optional<RuleType> parse(String value) {
        return Arrays.stream(values()).filter(type -> type.value().equals(value)).findFirst();
    }

    /** Checks the params of this type; throws {@link InvalidRule} naming the bad param. */
    public void checkParams(Map<String, Object> params) {
        switch (this) {
            case MAX_HOURS_PER_DAY -> number(params, "hours", 0, 24);
            case MAX_HOURS_PER_WEEK -> number(params, "hours", 0, 168);
            case MIN_REST_BETWEEN_SHIFTS -> number(params, "hours", 0, 48);
            case MAX_CONSECUTIVE_DAYS -> wholeNumber(params, "days", 1, 31);
            case MIN_SENIORITY_COUNT, MAX_SENIORITY_COUNT -> {
                oneOf(params, "level", SENIORITY);
                wholeNumber(params, "count", 0, 50);
            }
            case CONTRACT_HOURS_TARGET -> {
                var tolerance = numberParam(params, "tolerance_hours");
                if (tolerance < 0 || tolerance > 168) {
                    throw new InvalidRule("params.tolerance_hours", "INVALID_PARAMS", "tolerance_hours must be from 0 to 168.");
                }
            }
            case FAIR_DISTRIBUTION -> oneOf(params, "kind", java.util.List.of("night", "weekend", "holiday"));
            case REQUIRED_SKILLS, RESPECT_UNAVAILABILITY, RESPECT_PREFERENCES -> {
                if (!params.isEmpty()) {
                    throw new InvalidRule("params", "INVALID_PARAMS", value() + " takes no params.");
                }
            }
        }
    }

    /** A number param as a double; accepts numbers and numeric strings (as config files give them). */
    public static double numberParam(Map<String, Object> params, String name) {
        var value = params.get(name);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text.strip());
            } catch (NumberFormatException notANumber) {
                // reported below
            }
        }
        throw new InvalidRule("params." + name, "INVALID_PARAMS", name + " must be a number.");
    }

    private static void number(Map<String, Object> params, String name, double aboveExclusive, double atMost) {
        var value = numberParam(params, name);
        if (!(value > aboveExclusive && value <= atMost)) {
            throw new InvalidRule("params." + name, "INVALID_PARAMS",
                    name + " must be above " + clean(aboveExclusive) + " and at most " + clean(atMost) + ".");
        }
    }

    private static void wholeNumber(Map<String, Object> params, String name, int min, int max) {
        var value = numberParam(params, name);
        if (value != Math.rint(value) || value < min || value > max) {
            throw new InvalidRule("params." + name, "INVALID_PARAMS",
                    name + " must be a whole number from " + min + " to " + max + ".");
        }
    }

    private static void oneOf(Map<String, Object> params, String name, java.util.List<String> allowed) {
        if (!(params.get(name) instanceof String value) || !allowed.contains(value)) {
            throw new InvalidRule("params." + name, "INVALID_PARAMS", name + " must be one of " + allowed + ".");
        }
    }

    private static String clean(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }
}
