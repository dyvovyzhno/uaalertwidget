package se.muntian.uaalertwidget;

import android.content.Context;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** Words for an {@link AlertState}, in the phone's language. Shared by the widget, the tile and the app screen. */
final class AlertText {
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd.MM");

    private AlertText() { }

    /** The state in a few words, or that there is no fresh data: an old "no alert" must not read as the current one. */
    static String title(Context c, AlertState s) {
        return s.on >= 0 && s.old(System.currentTimeMillis()) ? c.getString(R.string.title_old) : state(c, s);
    }

    /** The state as last known, however old. */
    static String state(Context c, AlertState s) {
        if (s.on < 0) return c.getString(R.string.title_no_data);
        if (s.on == 1) return c.getString("AIR".equals(s.kind) || s.kind.isEmpty() ? R.string.title_air : R.string.title_alert);
        return c.getString(R.string.title_clear);
    }

    /** "Clear since 07:47", or why there is nothing newer. */
    static String since(Context c, AlertState s) {
        long now = System.currentTimeMillis();
        if (s.on < 0) return c.getString(s.failed ? R.string.offline_tap : R.string.tap_to_refresh);
        if (s.stale(now)) return s.failed ? c.getString(R.string.offline_prefix) + c.getString(R.string.data_as_of, when(c, s.checked)) : asOf(c, s);
        if (s.since <= 0) return s.on == 1 ? c.getString(R.string.on_now) : "";
        return c.getString(s.on == 1 ? R.string.since_alert : R.string.since_clear, when(c, s.since));
    }

    /** The same for the 2x2 widget, where "Offline" in front would push the time out of the line. */
    static String sinceMedium(Context c, AlertState s) {
        return s.on >= 0 && s.stale(System.currentTimeMillis()) ? asOf(c, s) : since(c, s);
    }

    /** Shorter still for the one-line widget, where the place name is the title. */
    static String sinceShort(Context c, AlertState s) {
        if (s.on < 0) return since(c, s);
        if (s.stale(System.currentTimeMillis())) return c.getString(R.string.short_as_of, when(c, s.checked));
        return s.since > 0 ? c.getString(s.on == 1 ? R.string.short_alert : R.string.short_clear, when(c, s.since)) : title(c, s);
    }

    /** For the Quick Settings tile, whose color does not tell the state: always the state in words, and first. */
    static String tile(Context c, AlertState s) {
        if (s.on < 0 || s.old(System.currentTimeMillis())) return title(c, s);
        boolean alert = s.on == 1;
        if (s.failed) return c.getString(alert ? R.string.tile_alert_as_of : R.string.tile_clear_as_of, when(c, s.checked));
        return s.since > 0 ? c.getString(alert ? R.string.tile_alert : R.string.tile_clear, when(c, s.since)) : title(c, s);
    }

    private static String asOf(Context c, AlertState s) {
        return c.getString(R.string.data_as_of_alone, when(c, s.checked));
    }

    /** The threat when on alert; how long the last one lasted when clear; with old data, what the state was then. */
    static String second(Context c, AlertState s) {
        if (s.on >= 0 && s.old(System.currentTimeMillis())) return c.getString(s.on == 1 ? R.string.was_alert : R.string.was_clear);
        return threat(c, s);
    }

    /** The threat when on alert; how long the last one lasted when clear. */
    static String threat(Context c, AlertState s) {
        if (s.on == 1) {
            if ("AIR".equals(s.kind)) {
                if ("Red".equals(s.level)) return c.getString(R.string.level_red);
                if ("Yellow".equals(s.level)) return c.getString(R.string.level_yellow);
                return "";
            }
            switch (s.kind) {
                case "ARTILLERY": return c.getString(R.string.kind_artillery);
                case "URBAN_FIGHTS": return c.getString(R.string.kind_urban);
                case "CHEMICAL": return c.getString(R.string.kind_chemical);
                case "NUCLEAR": return c.getString(R.string.kind_nuclear);
                default: return "";
            }
        }
        if (s.on == 0 && s.lastLen > 0) return c.getString(R.string.last_lasted, span(c, s.lastLen));
        return "";
    }

    /** "Last 24 h · 3 alerts", with the total time when there is room. */
    static String day(Context c, AlertState s, boolean full) {
        if (s.on < 0) return c.getString(R.string.day_head);
        int n = s.count24();
        if (n == 0) return c.getString(R.string.day_none);
        String count = c.getResources().getQuantityString(R.plurals.alerts, n, n);
        return c.getString(R.string.day_count, count + (full ? " · " + span(c, s.total24(System.currentTimeMillis())) : ""));
    }

    /** A time of day: "07:47", "yesterday 23:10" or "17.12 23:10". */
    static String when(Context c, long ms) {
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(zone);
        LocalDate today = LocalDate.now(zone);
        String hm = HM.format(t);
        if (t.toLocalDate().equals(today)) return hm;
        if (t.toLocalDate().equals(today.minusDays(1))) return c.getString(R.string.yesterday, hm);
        return DM.format(t) + " " + hm;
    }

    /** A length of time: "45 min", "2 h", "1 h 20 min". */
    static String span(Context c, long ms) {
        long m = Math.max(1, Math.round(ms / (double) AlertState.MIN));
        if (m < 60) return c.getString(R.string.minutes, (int) m);
        String h = c.getString(R.string.hours, (int) (m / 60));
        return m % 60 != 0 ? h + " " + c.getString(R.string.minutes, (int) (m % 60)) : h;
    }
}
