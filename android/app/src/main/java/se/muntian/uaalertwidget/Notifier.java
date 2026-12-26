package se.muntian.uaalertwidget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tells the user when an alert starts, its level changes or it ends, for every watched place whose notifications
 * are on. Works from any refresh: a push makes it immediate, the 5-minute check is the fallback.
 *
 * <p>In Android's notification settings for the app every such place is a group named after it, with two channels:
 * the start of an alert and its end. Only the user can change a channel's sound once it exists, so each place has
 * a channel pair with sound and one without, and only the pair of the place's current mode exists.
 */
final class Notifier {
    /** A place's notifications: with sound, silent (they still pop up, but make no sound and don't pause music), none. */
    static final int SOUND = 0, SILENT = 1, OFF = 2;

    /** Channels of the versions before 1.6, one set for all places. */
    private static final String[] OLD_CHANNELS = {"alert_on", "alert_off", "alert_on_quiet", "alert_off_quiet"};
    /** Android's settings list groups and channels by id: the app's own group goes after the places. */
    private static final String APP_GROUP = "z_app";

    private Notifier() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("notify", Context.MODE_PRIVATE);
    }

    // ---------- each place's mode ----------

    static int mode(Context c, String regionId) {
        SharedPreferences p = prefs(c);
        int m = p.getInt("m" + regionId, -1);
        // Not set yet: what the app-wide switches of 1.5 said, with sound unless turned off.
        return m >= 0 && m <= OFF ? m : defaultMode(p.getBoolean("on", true), p.getBoolean("sound", true));
    }

    static int defaultMode(boolean on, boolean sound) {
        return !on ? OFF : sound ? SOUND : SILENT;
    }

    static void setMode(Context c, String regionId, int mode) {
        prefs(c).edit().putInt("m" + regionId, mode).apply();
    }

    /** Whether any watched place notifies, so refreshes must go on without widgets too. */
    static boolean anyOn(Context c) {
        for (Region r : Places.all(c)) if (mode(c, r.id) != OFF) return true;
        return false;
    }

    // ---------- telling ----------

    /**
     * What changed between two states worth telling, or null. Pure, for tests. An air alert has its own start and end
     * ("air end") while another threat, such as artillery, stays on.
     */
    static String change(AlertState prev, AlertState now) {
        if (prev == null || prev.on < 0 || now.on < 0 || now.failed) return null;
        if (prev.on == 0 && now.on == 1) return "start";
        if (prev.on == 1 && now.on == 0) return "end";
        if (prev.on == 0) return null;
        if (prev.air() != now.air()) return now.air() ? "start" : "air end";
        // The alert last seen ended unseen, without a connection, and another one is on.
        if (prev.old(now.checked) && now.since > prev.checked) return "start";
        if (!prev.level.equals(now.level) && !now.level.isEmpty()) return "level";
        return null;
    }

    /**
     * Whether the new state is less of a threat than the one before: all clear, the air alert over, or its level down.
     * Told only when it is certain (see {@link Refresher}).
     */
    static boolean eases(AlertState prev, AlertState now) {
        if (prev.on != 1) return false;
        return now.on != 1 || (prev.air() && !now.air()) || ("Red".equals(prev.level) && !"Red".equals(now.level));
    }

    static void maybeNotify(Context c, Region r, AlertState prev, AlertState now) {
        String what = change(prev, now);
        int mode = mode(c, r.id);
        if (what == null || mode == OFF) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled()) return;
        sync(c);

        String place = r.shortName(c);
        boolean airEnd = "air end".equals(what), on = now.on == 1 && !airEnd;
        String title = (on ? AlertText.state(c, now) : c.getString(airEnd ? R.string.notify_air_clear : R.string.notify_clear)) + " · " + place;
        String text;
        if (airEnd) {
            String left = AlertText.threat(c, now);
            if (left.isEmpty()) left = AlertText.state(c, now);
            text = c.getString(R.string.notify_still_on, left.substring(0, 1).toLowerCase(Locale.ROOT) + left.substring(1));
        } else if (on) {
            String second = AlertText.threat(c, now);
            String since = now.since > 0 ? c.getString(R.string.since_alert, AlertText.when(c, now.since)) : "";
            text = second.isEmpty() ? since : since.isEmpty() ? second : second + " · " + since;
        } else {
            text = now.lastLen > 0 ? c.getString(R.string.last_lasted, AlertText.span(c, now.lastLen)) : "";
        }
        PendingIntent open = PendingIntent.getActivity(c, 4, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(c, channelId(r.id, mode == SILENT, on))
                .setSmallIcon(on ? R.drawable.ic_notify_alert : R.drawable.glyph_check)
                .setColor(on ? 0xFFB3261E : 0xFF024E6E)
                .setContentTitle(title)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setWhen(now.since > 0 && !airEnd ? now.since : System.currentTimeMillis())
                .setShowWhen(true);
        if (!text.isEmpty()) b.setContentText(text);
        try {
            // One notification per place: the end of an alert replaces its start.
            nm.notify("place", r.id.hashCode(), b.build());
        } catch (SecurityException ignored) {  // notifications not allowed
        }
    }

    // ---------- channels ----------

    /**
     * A place's group. Android's settings list groups by id, so it starts with the place's number
     * ({@link Places#number}): the groups keep the order of the app's list, and a place added again finds its group.
     */
    static String groupId(Context c, String regionId) {
        return groupId(Places.number(c, regionId), regionId);
    }

    static String groupId(int n, String regionId) {
        return String.format(Locale.ROOT, "g%03d_%s", n, regionId);
    }

    /**
     * The channel for the start (and level changes) or the end of alerts in a place, with sound or silent.
     * In the settings, within a group, "alert" sorts before "clear".
     */
    static String channelId(String regionId, boolean quiet, boolean start) {
        return "p" + regionId + (start ? "_alert" : "_clear") + (quiet ? "_quiet" : "");
    }

    /** Channels this class made and may delete; others (app updates, Firebase's own) are left alone. */
    static boolean ours(String channelId) {
        if (channelId.matches("p\\d+_(alert|clear)(_quiet)?")) return true;
        for (String o : OLD_CHANNELS) if (o.equals(channelId)) return true;
        return false;
    }

    static boolean ourGroup(String groupId) {
        return groupId.matches("g\\d+_\\d+");
    }

    /**
     * Makes Android's notification settings match the watched places and their modes: a named group per place
     * that notifies, its two channels, the app's own group for updates. Names follow the phone's language.
     * Cheap when nothing changed since the last call.
     */
    static synchronized void sync(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        List<Region> places = Places.all(c);
        StringBuilder sig = new StringBuilder().append(BuildConfig.VERSION_CODE).append('|')
                .append(c.getResources().getConfiguration().getLocales().toLanguageTags()).append('|').append(Updater.enabled());
        for (Region r : places) sig.append('|').append(r.id).append(':').append(mode(c, r.id)).append(':').append(r.shortName(c));
        if (sig.toString().equals(prefs(c).getString("channels", null))) return;

        Set<String> groups = new HashSet<>(), channels = new HashSet<>();
        for (Region r : places) {
            int m = mode(c, r.id);
            if (m == OFF) continue;
            String place = r.shortName(c), g = groupId(c, r.id);
            nm.createNotificationChannelGroup(new NotificationChannelGroup(g, place));
            groups.add(g);
            boolean quiet = m == SILENT;
            channels.add(create(c, nm, channelId(r.id, quiet, true), g, quiet ? R.string.channel_on_quiet : R.string.channel_on,
                    c.getString(quiet ? R.string.channel_on_desc_quiet : R.string.channel_on_desc, place), NotificationManager.IMPORTANCE_HIGH, !quiet));
            channels.add(create(c, nm, channelId(r.id, quiet, false), g, quiet ? R.string.channel_off_quiet : R.string.channel_off,
                    c.getString(quiet ? R.string.channel_off_desc_quiet : R.string.channel_off_desc, place), NotificationManager.IMPORTANCE_DEFAULT, !quiet));
        }
        if (Updater.enabled()) {
            nm.createNotificationChannelGroup(new NotificationChannelGroup(APP_GROUP, c.getString(R.string.channel_group_app)));
            NotificationChannel u = new NotificationChannel(Updater.CHANNEL, c.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT);
            u.setDescription(c.getString(R.string.update_channel_desc));
            u.setGroup(APP_GROUP);
            nm.createNotificationChannel(u);
        }

        // A deleted channel comes back with the user's own settings if the place notifies again.
        for (NotificationChannel ch : nm.getNotificationChannels())
            if (ours(ch.getId()) && !channels.contains(ch.getId())) nm.deleteNotificationChannel(ch.getId());
        for (NotificationChannelGroup g : nm.getNotificationChannelGroups())
            if (ourGroup(g.getId()) && !groups.contains(g.getId())) nm.deleteNotificationChannelGroup(g.getId());
        prefs(c).edit().putString("channels", sig.toString()).apply();
    }

    /** The next sync rebuilds everything, for a new language. */
    static void resync(Context c) {
        prefs(c).edit().remove("channels").apply();
        sync(c);
    }

    private static String create(Context c, NotificationManager nm, String id, String group, int name, String desc, int importance, boolean sound) {
        NotificationChannel ch = new NotificationChannel(id, c.getString(name), importance);
        ch.setDescription(desc);
        ch.setGroup(group);
        if (!sound) {  // high importance still pops up on screen; no sound means no audio focus, so music keeps playing
            ch.setSound(null, null);
            ch.enableVibration(false);
        }
        nm.createNotificationChannel(ch);
        return id;
    }

    /** True when the user turned off this place's alerts in Android's settings (its group or start channel). */
    static boolean blockedInAndroid(Context c, String regionId) {
        int m = mode(c, regionId);
        if (m == OFF) return false;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = nm.getNotificationChannel(channelId(regionId, m == SILENT, true));
        if (ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE) return true;
        if (Build.VERSION.SDK_INT >= 28) {
            NotificationChannelGroup g = nm.getNotificationChannelGroup(groupId(c, regionId));
            return g != null && g.isBlocked();
        }
        return false;
    }

    /** Android's notification settings: of the app, or of a place's alert channel when it is blocked there. */
    static Intent settings(Context c, String regionId) {
        if (regionId != null && blockedInAndroid(c, regionId)) {
            NotificationChannel ch = c.getSystemService(NotificationManager.class)
                    .getNotificationChannel(channelId(regionId, mode(c, regionId) == SILENT, true));
            if (ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE)
                return new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, c.getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID, ch.getId());
        }
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.getPackageName());
    }
}
