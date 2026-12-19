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
    private static final String CH_ON = "alert_on", CH_OFF = "alert_off";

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
        Notification.Builder b = new Notification.Builder(c, on ? CH_ON : CH_OFF)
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
        NotificationChannel on = new NotificationChannel(CH_ON, c.getString(R.string.channel_on), NotificationManager.IMPORTANCE_HIGH);
        on.setDescription(c.getString(R.string.channel_on_desc));
        NotificationChannel off = new NotificationChannel(CH_OFF, c.getString(R.string.channel_off), NotificationManager.IMPORTANCE_DEFAULT);
        off.setDescription(c.getString(R.string.channel_off_desc));
        nm.createNotificationChannel(on);
        nm.createNotificationChannel(off);
    }
}
