package com.okulservisi.backend.serviceplan.entity;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** §33 hafta günü bit maskesi: bit 0 = Pazartesi … bit 6 = Pazar (DB: {@code service_plan.weekdays}). */
public final class Weekdays {

    private static final String[] SHORT = {"Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz"};

    private Weekdays() {
    }

    public static int bit(DayOfWeek day) {
        return 1 << (day.getValue() - 1);
    }

    public static short toMask(Collection<DayOfWeek> days) {
        int mask = 0;
        for (DayOfWeek day : days) {
            if (day != null) {
                mask |= bit(day);
            }
        }
        return (short) mask;
    }

    public static boolean contains(int mask, DayOfWeek day) {
        return (mask & bit(day)) != 0;
    }

    /** Pazartesi → Pazar sırasıyla. */
    public static List<DayOfWeek> toList(int mask) {
        List<DayOfWeek> days = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            if (contains(mask, day)) {
                days.add(day);
            }
        }
        return days;
    }

    /** Örn. "Pzt, Sal, Çar". */
    public static String shortLabel(int mask) {
        List<String> parts = new ArrayList<>();
        for (DayOfWeek day : toList(mask)) {
            parts.add(SHORT[day.getValue() - 1]);
        }
        return String.join(", ", parts);
    }
}
