package org.example.scheduler;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

/**
 * Parses a standard 5-field cron expression and evaluates whether a given time matches.
 * <p>
 * Format: minute hour day-of-month month day-of-week
 * <p>
 * Supports: *, single values, comma-separated lists, ranges (1-5), and step values (&#42;/5, 1-30/2).
 */
public class CronExpression {

    private final String raw;
    private final Set<Integer> minutes;
    private final Set<Integer> hours;
    private final Set<Integer> daysOfMonth;
    private final Set<Integer> months;
    private final Set<Integer> daysOfWeek;

    public CronExpression(String expression) {
        this.raw = expression.trim();
        String[] parts = this.raw.split("\\s+");
        if (parts.length != 5) {
            throw new IllegalArgumentException(
                    "Cron expression must have exactly 5 fields, got " + parts.length + ": " + expression);
        }

        this.minutes = parseField(parts[0], 0, 59);
        this.hours = parseField(parts[1], 0, 23);
        this.daysOfMonth = parseField(parts[2], 1, 31);
        this.months = parseField(parts[3], 1, 12);
        this.daysOfWeek = parseField(parts[4], 0, 6); // 0 = Sunday
    }

    /**
     * Returns true if the given time matches this cron expression (evaluated to the minute).
     */
    public boolean matches(LocalDateTime dateTime) {
        int minute = dateTime.getMinute();
        int hour = dateTime.getHour();
        int dom = dateTime.getDayOfMonth();
        int month = dateTime.getMonthValue();
        // java.time: Monday=1 .. Sunday=7  →  cron: Sunday=0 .. Saturday=6
        int dow = dateTime.getDayOfWeek().getValue() % 7;

        return minutes.contains(minute)
                && hours.contains(hour)
                && daysOfMonth.contains(dom)
                && months.contains(month)
                && daysOfWeek.contains(dow);
    }

    // ---- parsing helpers ----

    private static Set<Integer> parseField(String field, int min, int max) {
        Set<Integer> values = new TreeSet<>();
        String[] segments = field.split(",");
        for (String segment : segments) {
            if (segment.contains("/")) {
                parseStepSegment(segment, min, max, values);
            } else if (segment.contains("-")) {
                parseRangeSegment(segment, values);
            } else if (segment.equals("*")) {
                for (int i = min; i <= max; i++) {
                    values.add(i);
                }
            } else {
                int val = Integer.parseInt(segment);
                validateRange(val, min, max, field);
                values.add(val);
            }
        }
        return values;
    }

    private static void parseRangeSegment(String segment, Set<Integer> values) {
        String[] rangeParts = segment.split("-");
        int start = Integer.parseInt(rangeParts[0]);
        int end = Integer.parseInt(rangeParts[1]);
        for (int i = start; i <= end; i++) {
            values.add(i);
        }
    }

    private static void parseStepSegment(String segment, int min, int max, Set<Integer> values) {
        String[] stepParts = segment.split("/");
        int step = Integer.parseInt(stepParts[1]);

        int start;
        int end;
        if (stepParts[0].equals("*")) {
            start = min;
            end = max;
        } else if (stepParts[0].contains("-")) {
            String[] rangeParts = stepParts[0].split("-");
            start = Integer.parseInt(rangeParts[0]);
            end = Integer.parseInt(rangeParts[1]);
        } else {
            start = Integer.parseInt(stepParts[0]);
            end = max;
        }

        for (int i = start; i <= end; i += step) {
            values.add(i);
        }
    }

    private static void validateRange(int val, int min, int max, String field) {
        if (val < min || val > max) {
            throw new IllegalArgumentException(
                    "Value " + val + " out of range [" + min + "-" + max + "] in field: " + field);
        }
    }

    @Override
    public String toString() {
        return raw;
    }
}
