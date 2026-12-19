package se.muntian.uaalertwidget;

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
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
    private static final String CHANNEL = "updates";
    private static final String APK_MIME = "application/vnd.android.package-archive";

    enum Download { NONE, RUNNING, DONE, FAILED }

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
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT));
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

    // ---------- download and install ----------

    private static File apk(Context c, int code) {
        return new File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "UAAlertsWidget-" + code + ".apk");
    }

    /** Starts downloading the release; it keeps going when the app is closed. */
    static void download(Context c, Release r) {
        File f = apk(c, r.code);
        if (f.exists()) f.delete();
        DownloadManager dm = c.getSystemService(DownloadManager.class);
        long old = prefs(c).getLong("dl_id", -1);
        if (old >= 0) dm.remove(old);
        long id = dm.enqueue(new DownloadManager.Request(Uri.parse(r.url))
                .setTitle("UA Alerts Widget " + r.name)
                .setMimeType(APK_MIME)
                .setDestinationUri(Uri.fromFile(f)));
        prefs(c).edit().putLong("dl_id", id).putInt("dl_code", r.code).apply();
    }

    /** How the download of the newest known release is going. */
    static Download downloadState(Context c) {
        SharedPreferences p = prefs(c);
        long id = p.getLong("dl_id", -1);
        Release r = known(c);
        if (id < 0 || r == null || p.getInt("dl_code", 0) != r.code) return Download.NONE;
        DownloadManager dm = c.getSystemService(DownloadManager.class);
        try (Cursor q = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (q == null || !q.moveToFirst()) return Download.NONE;
            int st = q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (st == DownloadManager.STATUS_SUCCESSFUL) return Download.DONE;
            if (st == DownloadManager.STATUS_FAILED) return Download.FAILED;
            return Download.RUNNING;
        }
    }

    static boolean isOurs(Context c, long downloadId) {
        return downloadId >= 0 && downloadId == prefs(c).getLong("dl_id", -1);
    }

    /** Opens the system installer for the finished download; false when there is none. */
    static boolean install(Context c) {
        long id = prefs(c).getLong("dl_id", -1);
        if (id < 0) return false;
        Uri uri = c.getSystemService(DownloadManager.class).getUriForDownloadedFile(id);
        if (uri == null) return false;
        c.startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
        return true;
    }

    /** After an update: forget the installed download and delete its APK. */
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

    /** Asks for the notification permission once, and only where there are updates to tell about. */
    static boolean shouldAskNotifications(Context c) {
        if (!enabled() || prefs(c).getBoolean("asked_notify", false)) return false;
        prefs(c).edit().putBoolean("asked_notify", true).apply();
        return true;
    }
}
