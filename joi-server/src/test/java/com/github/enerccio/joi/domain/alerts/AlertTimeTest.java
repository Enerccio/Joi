package com.github.enerccio.joi.domain.alerts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.service.impl.AlertServiceImplAccess;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How she writes when ({@link AlertTime}), how alerts are kept ({@link Alerts}) and how arguments are checked against a function. */
class AlertTimeTest {

    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 2, 19, 10, 0, 0, ZoneId.of("Europe/Prague"));

    @Test
    void aCronExpressionRepeatsAndOneTimeIsOnce() {
        assertThat(AlertTime.parse("0 21 * * *", NOW)).isEqualTo(new AlertTime.When("0 0 21 * * *", null));
        assertThat(AlertTime.parse("0 0 21 * * *", NOW).cron()).isEqualTo("0 0 21 * * *");
        assertThat(AlertTime.parse("@daily", NOW).cron()).isEqualTo("@daily");
        assertThat(AlertTime.shortCron("0 0 21 * * *")).isEqualTo("0 21 * * *");

        assertThat(AlertTime.parse("20m", NOW).at()).isEqualTo(NOW.plusMinutes(20).toInstant());
        assertThat(AlertTime.parse("in 2 hours", NOW).at()).isEqualTo(NOW.plusHours(2).toInstant());
        assertThat(AlertTime.parse("1d", NOW).at()).isEqualTo(NOW.plusDays(1).toInstant());
        // a time of day: today, or tomorrow when it has passed
        assertThat(AlertTime.parse("21:30", NOW).at()).isEqualTo(NOW.withHour(21).withMinute(30).toInstant());
        assertThat(AlertTime.parse("8:00", NOW).at()).isEqualTo(NOW.plusDays(1).withHour(8).withMinute(0).toInstant());
        // a date and time: the server's zone, or its offset
        assertThat(AlertTime.parse("2026-12-03T18:00", NOW).at()).isEqualTo(ZonedDateTime.of(2026, 12, 3, 18, 0, 0, 0, NOW.getZone()).toInstant());
        assertThat(AlertTime.parse("2026-12-03 18:00", NOW).at()).isEqualTo(ZonedDateTime.of(2026, 12, 3, 18, 0, 0, 0, NOW.getZone()).toInstant());
        assertThat(AlertTime.parse("2026-12-03T18:00Z", NOW).at()).isEqualTo(Instant.parse("2026-12-03T18:00:00Z"));
    }

    @Test
    void whatCannotBeAnAlertIsSaidPlainly() {
        assertThatThrownBy(() -> AlertTime.parse("*/5 * * * *", NOW)).hasMessageContaining("more often than every 15 minutes");
        assertThatThrownBy(() -> AlertTime.parse("at nine", NOW)).hasMessageContaining("Not a time or a cron expression");
        assertThatThrownBy(() -> AlertTime.parse("2026-12-01T18:00", NOW)).hasMessageContaining("passed");
        assertThatThrownBy(() -> AlertTime.parse("2028-12-01T18:00", NOW)).hasMessageContaining("a year");
        assertThatThrownBy(() -> AlertTime.parse("  ", NOW)).hasMessageContaining("Give when");
        assertThatThrownBy(() -> AlertTime.parse("0 0 30 2 *", NOW)).hasMessageContaining("never goes off");
    }

    @Test
    void alertsAreKeptAsJsonAndWhatCannotBeReadIsLeftOut() {
        Alert once = new Alert("a1", null, Instant.parse("2026-12-03T17:00:00Z"), "call mom", null, null, Instant.parse("2026-12-02T18:00:00Z"));
        Alert daily = new Alert("a2", "0 0 21 * * *", null, "Japanese", "lingollm_usage",
                JsonParser.parseString("{\"days\":1}").getAsJsonObject(), Instant.parse("2026-12-02T18:00:00Z"));
        String json = Alerts.write(List.of(once, daily));
        assertThat(Alerts.read(json)).containsExactly(once, daily);
        Alert gone = daily.wentOff(Instant.parse("2026-12-02T20:00:00Z"));
        assertThat(Alerts.read(Alerts.write(List.of(gone))).getFirst().last()).isEqualTo(Instant.parse("2026-12-02T20:00:00Z"));
        assertThat(daily.call()).isEqualTo("lingollm_usage {\"days\":1}");
        assertThat(once.call()).isNull();
        assertThat(Alerts.write(List.of())).isNull();
        assertThat(Alerts.read("[{\"id\":\"x\"},{\"cron\":\"0 0 21 * * *\"},3,{\"id\":\"y\",\"cron\":\"0 0 21 * * *\",\"at\":\"2026-12-03T17:00:00Z\"}]")).isEmpty();
        assertThat(Alerts.read("not json")).isEmpty();
    }

    @Test
    void theArgumentsAreCheckedAgainstTheFunctionsParameters() {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("days").put("type", "integer");
        properties.putObject("profile").put("type", "string");
        properties.putObject("mode").put("type", "string").putArray("enum").add("list").add("read");
        schema.putArray("required").add("mode");

        assertThat(AlertServiceImplAccess.check(schema, "{\"mode\":\"list\",\"days\":1}")).isNull();
        assertThat(AlertServiceImplAccess.check(schema, "{\"mode\":\"list\",\"days\":1.0}")).isNull();
        assertThat(AlertServiceImplAccess.check(schema, "{\"days\":1}")).isEqualTo("\"mode\" is required");
        assertThat(AlertServiceImplAccess.check(schema, "{\"mode\":\"list\",\"days\":\"one\"}")).isEqualTo("\"days\" is not of the type integer");
        assertThat(AlertServiceImplAccess.check(schema, "{\"mode\":\"list\",\"days\":1.5}")).isEqualTo("\"days\" is not of the type integer");
        assertThat(AlertServiceImplAccess.check(schema, "{\"mode\":\"write\"}")).isEqualTo("\"mode\" is one of list, read");
        assertThat(AlertServiceImplAccess.check(schema, "{\"mode\":\"list\",\"day\":1}")).startsWith("no parameter \"day\"");
        assertThat(AlertServiceImplAccess.check(null, "{\"anything\":1}")).isNull();
    }
}
