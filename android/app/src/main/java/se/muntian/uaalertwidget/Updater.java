package se.muntian.uaalertwidget;

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * App updates from GitHub releases. The prod app reads the latest release of {@link BuildConfig#UPDATE_REPO};
 * its APK is named like UAAlertsWidget-1.4-5.apk, where the last number is the version code. Android itself
 * refuses an update signed with another key, so a planted APK could not replace the app.
 */
final class Updater {
    private static final Pattern CODE = Pattern.compile("-(\\d{1,9})\\.apk$");
    private static final long DAY = 86_400_000L;
    static final String CHANNEL = "updates";

    static final class Release {
        final int code;
        final String name, url;

        Release(int code, String name, String url) {
            this.code = code;
            this.name = name;
            this.url = url;
        }
    }

    private Updater() { }

    static boolean enabled() {
        return !BuildConfig.UPDATE_URL.isEmpty();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("updates", Context.MODE_PRIVATE);
    }

    // ---------- finding a new version ----------

    /** Where APKs may come from: the release downloads of the repository, or for a local test the mock server. */
    static String trustedPrefix() {
        if (!BuildConfig.UPDATE_REPO.isEmpty()) return "https://github.com/" + BuildConfig.UPDATE_REPO + "/releases/download/";
        String u = BuildConfig.UPDATE_URL;
        int slash = u.indexOf('/', u.indexOf("://") + 3);
        return slash < 0 ? u + "/" : u.substring(0, slash + 1);
    }

    /** The release described by GitHub's "latest release" JSON if it is newer than {@code current}, else null. */
    static Release parse(JSONObject r, int current, String trustedPrefix) {
        JSONArray assets = r.optJSONArray("assets");
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            Matcher m = CODE.matcher(a.optString("name"));
            String url = a.optString("browser_download_url");
            if (!m.find() || !url.startsWith(trustedPrefix)) continue;
            int code;
            try {
                code = Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (code <= current) return null;
            return new Release(code, r.optString("tag_name").replaceFirst("^v", ""), url);
        }
        return null;
    }

    /** Asks GitHub; remembers the answer. Network: call off the main thread. */
    static Release check(Context c) throws Exception {
        if (!enabled()) return null;
        // The time of the attempt, not of success: a missing release or an outage is not retried every 5 minutes.
        prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply();
        Release r = parse(new JSONObject(Http.get(BuildConfig.UPDATE_URL)), BuildConfig.VERSION_CODE, trustedPrefix());
        SharedPreferences.Editor e = prefs(c).edit();
        if (r == null) e.remove("rel_code").remove("rel_name").remove("rel_url");
        else e.putInt("rel_code", r.code).putString("rel_name", r.name).putString("rel_url", r.url);
        e.apply();
        return r;
    }

    /** The newer release found last time, if any. */
    static Release known(Context c) {
        SharedPreferences p = prefs(c);
        int code = p.getInt("rel_code", 0);
        if (code <= BuildConfig.VERSION_CODE) return null;
        return new Release(code, p.getString("rel_name", ""), p.getString("rel_url", ""));
    }

    static long lastCheck(Context c) {
        return prefs(c).getLong("checked", 0);
    }

    /** Once a day, from the widget refresh: tell the user once per new version. */
    static void dailyCheck(Context c) {
        if (!enabled() || System.currentTimeMillis() - lastCheck(c) < DAY) return;
        try {
            Release r = check(c);
            if (r == null || prefs(c).getInt("notified", 0) >= r.code) return;
            prefs(c).edit().putInt("notified", r.code).apply();
            notify(c, r);
        } catch (Exception ignored) {
        }
    }

    private static void notify(Context c, Release r) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled()) return;
        Notifier.sync(c);  // the channel, in the app's group
        PendingIntent open = PendingIntent.getActivity(c, 3, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_update)
                .setContentTitle(c.getString(R.string.update_title, r.name))
                .setContentText(c.getString(R.string.update_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(1, n);
        } catch (SecurityException ignored) {  // notifications not allowed
        }
    }

    // ---------- getting it ----------

    /**
     * Opens the release's APK in the browser, which downloads it; opening the file starts Android's installer.
     * The app does not install anything itself: Google Play Protect blocks apps that hold the permission to
     * install packages as harmful, whatever they install. False when no app can open the link.
     */
    static boolean open(Context c, Release r) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    /** Up to 1.6.3 the app downloaded updates itself: forget that download and delete its APK once installed. */
    static void cleanup(Context c) {
        SharedPreferences p = prefs(c);
        long id = p.getLong("dl_id", -1);
        if (id >= 0 && p.getInt("dl_code", 0) <= BuildConfig.VERSION_CODE) {
            c.getSystemService(DownloadManager.class).remove(id);
            p.edit().remove("dl_id").remove("dl_code").apply();
        }
        File dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        File[] files = dir != null ? dir.listFiles() : null;
        if (files == null) return;
        for (File f : files) {
            Matcher m = Pattern.compile("^UAAlertsWidget-(\\d{1,9})\\.apk$").matcher(f.getName());
            if (m.find() && Integer.parseInt(m.group(1)) <= BuildConfig.VERSION_CODE) f.delete();
        }
    }
}
