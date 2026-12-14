package org.shiftify.rules.validation.domain;

import java.time.DayOfWeek;

/** One slot of an employee's recurring week, in local wall-clock minutes; {@code endMinute} may be 1440. */
public record WeeklySlot(DayOfWeek day, int startMinute, int endMinute, Kind kind) {
    public enum Kind { UNAVAILABLE, PREFER_NOT, PREFER }

    public String describe() {
        return day.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " "
                + clock(startMinute) + "–" + clock(endMinute);
    }

    private static String clock(int minute) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }
}
