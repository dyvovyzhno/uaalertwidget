package se.muntian.uaalertwidget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Tells the user when an alert starts, its level changes or it ends, for every place in use. Works from any refresh:
 * a push makes it immediate, the 5-minute check is the fallback.
 */
final class Notifier {
    // Android lets nobody but the user change a channel's sound once it exists, so the quiet variant gets its own channels.
    private static final String CH_ON = "alert_on", CH_OFF = "alert_off", CH_ON_QUIET = "alert_on_quiet", CH_OFF_QUIET = "alert_off_quiet";

    private Notifier() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("notify", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean("on", true);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).apply();
    }

    /** Whether notifications make a sound; without it they still pop up, but stay silent and don't pause music. */
    static boolean sound(Context c) {
        return prefs(c).getBoolean("sound", true);
    }

    static void setSound(Context c, boolean sound) {
        prefs(c).edit().putBoolean("sound", sound).apply();
    }

    /** What changed between two states worth telling, or null. Pure, for tests. */
    static String change(AlertState prev, AlertState now) {
        if (prev == null || prev.on < 0 || now.on < 0 || now.failed) return null;
        if (prev.on == 0 && now.on == 1) return "start";
        if (prev.on == 1 && now.on == 0) return "end";
        if (prev.on == 1 && !prev.level.equals(now.level) && !now.level.isEmpty()) return "level";
        return null;
    }

    static void maybeNotify(Context c, Region r, AlertState prev, AlertState now) {
        String what = change(prev, now);
        if (what == null || !enabled(c)) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled()) return;
        channels(c, nm);

        String place = r.shortName(c);
        boolean on = now.on == 1;
        String title = (on ? AlertText.title(c, now) : c.getString(R.string.notify_clear)) + " · " + place;
        String text;
        if (on) {
            String second = AlertText.second(c, now);
            String since = now.since > 0 ? c.getString(R.string.since_alert, AlertText.when(c, now.since)) : "";
            text = second.isEmpty() ? since : since.isEmpty() ? second : second + " · " + since;
        } else {
            text = now.lastLen > 0 ? c.getString(R.string.last_lasted, AlertText.span(c, now.lastLen)) : "";
        }
        PendingIntent open = PendingIntent.getActivity(c, 4, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(c, sound(c) ? (on ? CH_ON : CH_OFF) : (on ? CH_ON_QUIET : CH_OFF_QUIET))
                .setSmallIcon(on ? R.drawable.shape_tri : R.drawable.glyph_check)
                .setColor(on ? 0xFFB3261E : 0xFF024E6E)
                .setContentTitle(title)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setWhen(now.since > 0 ? now.since : System.currentTimeMillis())
                .setShowWhen(true);
        if (!text.isEmpty()) b.setContentText(text);
        try {
            // One notification per place: the end of an alert replaces its start.
            nm.notify("place", r.id.hashCode(), b.build());
        } catch (SecurityException ignored) {  // notifications not allowed
        }
    }

    static void channels(Context c, NotificationManager nm) {
        nm.createNotificationChannel(channel(c, CH_ON, R.string.channel_on, R.string.channel_on_desc, NotificationManager.IMPORTANCE_HIGH, true));
        nm.createNotificationChannel(channel(c, CH_OFF, R.string.channel_off, R.string.channel_off_desc, NotificationManager.IMPORTANCE_DEFAULT, true));
        nm.createNotificationChannel(channel(c, CH_ON_QUIET, R.string.channel_on_quiet, R.string.channel_on_desc, NotificationManager.IMPORTANCE_HIGH, false));
        nm.createNotificationChannel(channel(c, CH_OFF_QUIET, R.string.channel_off_quiet, R.string.channel_off_desc, NotificationManager.IMPORTANCE_DEFAULT, false));
    }

    private static NotificationChannel channel(Context c, String id, int name, int desc, int importance, boolean sound) {
        NotificationChannel ch = new NotificationChannel(id, c.getString(name), importance);
        ch.setDescription(c.getString(desc));
        if (!sound) {  // high importance still pops up on screen; no sound means no audio focus, so music keeps playing
            ch.setSound(null, null);
            ch.enableVibration(false);
        }
        return ch;
    }
}
