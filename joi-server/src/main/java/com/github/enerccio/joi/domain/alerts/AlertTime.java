package com.github.enerccio.joi.domain.alerts;

import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.support.CronExpression;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code when} of an alert as she writes it: a cron expression of five fields (or six, or a macro such as {@code @daily}) for a
 * repeating alert, or one time: in a while ({@code 20m}, {@code 2h}, {@code 1d}, {@code in 90 minutes}), a time of day
 * ({@code 18:30}: today, or tomorrow when it has passed) or a date and time ({@code 2026-12-03T18:00}, the server's zone unless it
 * has an offset). The server's clock and zone.
 */
public final class AlertTime {

    /** The shortest time between two times of a repeating alert. */
    public static final Duration MIN_INTERVAL = Duration.ofMinutes(15);
    /** How far ahead a one-time alert may be. */
    public static final Duration MAX_AHEAD = Duration.ofDays(366);

    private static final Pattern IN = Pattern.compile("(?:in\\s+)?(\\d{1,6})\\s*(m|min|mins|minutes?|h|hrs?|hours?|d|days?)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CLOCK = Pattern.compile("\\d{1,2}:\\d{2}");

    /** What {@code when} means: a cron expression (six fields) or a time. */
    public record When(String cron, Instant at) {
    }

    private AlertTime() {
    }

    /**
     * Reads {@code when}.
     *
     * @throws IllegalArgumentException with what is wrong, for her
     */
    public static When parse(String when, ZonedDateTime now) {
        String text = StringUtils.normalizeSpace(StringUtils.defaultString(when));
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Give when: a cron expression such as \"0 21 * * *\" (every day at 21:00), a time such as "
                    + "\"18:30\" or \"2026-12-03T18:00\", or a while such as \"20m\" or \"2h\"");
        }
        Matcher in = IN.matcher(text);
        if (in.matches()) {
            long amount = Long.parseLong(in.group(1));
            String unit = in.group(2).toLowerCase(Locale.ROOT);
            Duration duration = unit.startsWith("m") ? Duration.ofMinutes(amount) : unit.startsWith("h") ? Duration.ofHours(amount)
                    : Duration.ofDays(amount);
            return once(now.plus(duration).toInstant(), now);
        }
        if (CLOCK.matcher(text).matches()) {
            LocalTime time = parseTime(text);
            ZonedDateTime at = now.with(time).withSecond(0).withNano(0);
            return once((at.isAfter(now) ? at : at.plusDays(1)).toInstant(), now);
        }
        if (Character.isDigit(text.charAt(0)) && text.length() >= 10 && text.charAt(4) == '-') {
            return once(parseDate(text, now), now);
        }
        String cron = !text.startsWith("@") && text.split(" ").length == 5 ? "0 " + text : text;
        CronExpression expression;
        try {
            expression = CronExpression.parse(cron);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a time or a cron expression: \"" + text + "\" (" + e.getMessage() + "). A cron expression "
                    + "has five fields: minute, hour, day of month, month, day of week, e.g. \"0 21 * * *\" for 21:00 every day, "
                    + "\"30 8 * * MON-FRI\" for 8:30 on workdays");
        }
        ZonedDateTime first = expression.next(now);
        if (first == null) {
            throw new IllegalArgumentException("The cron expression \"" + text + "\" never goes off");
        }
        ZonedDateTime second = expression.next(first);
        if (second != null && Duration.between(first, second).compareTo(MIN_INTERVAL) < 0) {
            throw new IllegalArgumentException("The cron expression \"" + text + "\" goes off more often than every "
                    + MIN_INTERVAL.toMinutes() + " minutes");
        }
        return new When(cron, null);
    }

    private static When once(Instant at, ZonedDateTime now) {
        if (!at.isAfter(now.toInstant())) {
            throw new IllegalArgumentException("That time has passed: now is " + now.toLocalDateTime().withNano(0));
        }
        if (Duration.between(now.toInstant(), at).compareTo(MAX_AHEAD) > 0) {
            throw new IllegalArgumentException("An alert is at most a year ahead");
        }
        return new When(null, at);
    }

    private static LocalTime parseTime(String text) {
        try {
            return LocalTime.parse(text.length() == 4 ? "0" + text : text);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Not a time of day: \"" + text + "\"");
        }
    }

    private static Instant parseDate(String text, ZonedDateTime now) {
        String iso = text.replace(' ', 'T');
        try {
            return OffsetDateTime.parse(iso).toInstant();
        } catch (DateTimeParseException e) {
            // no offset: the server's zone
        }
        try {
            return LocalDateTime.parse(iso).atZone(now.getZone()).toInstant();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Not a date and time: \"" + text + "\" (write it as 2026-12-03T18:00)");
        }
    }

    /** When a repeating alert goes off next after {@code after}, null for never (or a cron that cannot be read). */
    public static ZonedDateTime next(String cron, ZonedDateTime after) {
        try {
            return CronExpression.parse(cron).next(after);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The cron expression without the seconds put before five fields. */
    public static String shortCron(String cron) {
        return cron.startsWith("0 ") && cron.split(" ").length == 6 ? cron.substring(2) : cron;
    }
}
