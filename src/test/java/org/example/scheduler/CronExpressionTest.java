package org.example.scheduler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class CronExpressionTest {

    // ---- wildcard / every-minute ----

    @Test
    void everyMinuteMatchesAnyTime() {
        CronExpression cron = new CronExpression("* * * * *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 0)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 6, 15, 12, 30)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 12, 31, 23, 59)));
    }

    // ---- fixed values ----

    @Test
    void dailyAtOneAm() {
        // "0 1 * * *" → minute=0, hour=1
        CronExpression cron = new CronExpression("0 1 * * *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 4, 29, 1, 0)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 4, 29, 1, 1)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 4, 29, 2, 0)));
    }

    // ---- comma-separated lists ----

    @Test
    void commaListMinutes() {
        CronExpression cron = new CronExpression("0,15,30,45 * * * *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 5, 0)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 5, 15)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 5, 30)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 5, 45)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 5, 10)));
    }

    // ---- ranges ----

    @Test
    void rangeHours() {
        // Only hours 9-17 (business hours)
        CronExpression cron = new CronExpression("0 9-17 * * *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 9, 0)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 17, 0)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 8, 0)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 18, 0)));
    }

    // ---- step values ----

    @Test
    void everyFiveMinutes() {
        CronExpression cron = new CronExpression("*/5 * * * *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 0)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 5)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 55)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 3)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 58)));
    }

    @Test
    void rangeWithStep() {
        // 1-30/10 → 1, 11, 21
        CronExpression cron = new CronExpression("1-30/10 * * * *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 1)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 11)));
        assertTrue(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 21)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 31)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 1, 1, 0, 0)));
    }

    // ---- day-of-week ----

    @Test
    void weekdaysOnly() {
        // "0 9 * * 1-5" → Mon-Fri at 09:00
        CronExpression cron = new CronExpression("0 9 * * 1-5");
        // 2026-04-29 is a Wednesday (dow=3)
        assertTrue(cron.matches(LocalDateTime.of(2026, 4, 29, 9, 0)));
        // 2026-04-27 is a Monday
        assertTrue(cron.matches(LocalDateTime.of(2026, 4, 27, 9, 0)));
        // 2026-04-26 is a Sunday (dow=0)
        assertFalse(cron.matches(LocalDateTime.of(2026, 4, 26, 9, 0)));
        // 2026-05-02 is a Saturday (dow=6)
        assertFalse(cron.matches(LocalDateTime.of(2026, 5, 2, 9, 0)));
    }

    @Test
    void sundayIsZero() {
        // "0 0 * * 0" → Sunday only
        CronExpression cron = new CronExpression("0 0 * * 0");
        // 2026-04-26 is Sunday
        assertTrue(cron.matches(LocalDateTime.of(2026, 4, 26, 0, 0)));
        // 2026-04-27 is Monday
        assertFalse(cron.matches(LocalDateTime.of(2026, 4, 27, 0, 0)));
    }

    // ---- specific day-of-month + month ----

    @Test
    void specificDayAndMonth() {
        // "30 12 25 12 *" → Dec 25 at 12:30
        CronExpression cron = new CronExpression("30 12 25 12 *");
        assertTrue(cron.matches(LocalDateTime.of(2026, 12, 25, 12, 30)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 12, 24, 12, 30)));
        assertFalse(cron.matches(LocalDateTime.of(2026, 11, 25, 12, 30)));
    }

    // ---- parameterized boundary tests ----

    @ParameterizedTest
    @CsvSource({
            "0 0 1 1 *, 2026-01-01T00:00, true",
            "59 23 31 12 *, 2026-12-31T23:59, true",
            "0 0 1 1 *, 2026-01-01T00:01, false"
    })
    void boundaryValues(String expr, String dateTime, boolean expected) {
        CronExpression cron = new CronExpression(expr);
        assertEquals(expected, cron.matches(LocalDateTime.parse(dateTime)));
    }

    // ---- error handling ----

    @Test
    void invalidFieldCountThrows() {
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("* * *"));
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("* * * * * *"));
    }

    @Test
    void outOfRangeValueThrows() {
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("60 * * * *"));
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("* 24 * * *"));
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("* * 0 * *"));
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("* * * 13 *"));
        assertThrows(IllegalArgumentException.class, () -> new CronExpression("* * * * 7"));
    }

    @Test
    void toStringReturnsRawExpression() {
        assertEquals("*/5 9-17 * * 1-5", new CronExpression("*/5 9-17 * * 1-5").toString());
    }
}
