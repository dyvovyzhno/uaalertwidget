package se.muntian.uaalertwidget;

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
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
 * Checks the GitHub releases of {@link BuildConfig#UPDATE_REPO} for a newer APK.
 * A release's APK is named like UAAlertsWidget-1.4-5.apk; the last number is the version code.
 */
final class Updater {
    private static final Pattern CODE = Pattern.compile("-(\\d+)\\.apk$");
    private static final long DAY = 86_400_000L;
    private static final String CHANNEL = "updates";

    static final class Release {
        final int code;
        final String name, url, notes;
        Release(int code, String name, String url, String notes) { this.code = code; this.name = name; this.url = url; this.notes = notes; }
    }

    static boolean enabled() {
        return !BuildConfig.UPDATE_REPO.isEmpty();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("updates", Context.MODE_PRIVATE);
    }

    /** The newest release if it is newer than this build, else null. Network; call off the main thread. */
    static Release check(Context c) throws Exception {
        if (!enabled()) return null;
        JSONObject r = new JSONObject(AlertState.get("https://api.github.com/repos/" + BuildConfig.UPDATE_REPO + "/releases/latest"));
        prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply();
        JSONArray assets = r.optJSONArray("assets");
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            Matcher m = CODE.matcher(a.optString("name"));
            if (!m.find()) continue;
            int code = Integer.parseInt(m.group(1));
            if (code <= BuildConfig.VERSION_CODE) return null;
            String name = r.optString("tag_name").replaceFirst("^v", "");
            return new Release(code, name, a.optString("browser_download_url"), r.optString("body"));
        }
        return null;
    }

    /** Once a day, from the widget refresh: tell the user once per new version. */
    static void dailyCheck(Context c) {
        if (!enabled() || System.currentTimeMillis() - prefs(c).getLong("checked", 0) < DAY) return;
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
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 3, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.shape_tri)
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

    /** Starts downloading the APK; returns the download id. */
    static long download(Context c, Release r) {
        File dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        File f = new File(dir, "UAAlertsWidget-" + r.code + ".apk");
        if (f.exists()) f.delete();
        DownloadManager dm = c.getSystemService(DownloadManager.class);
        DownloadManager.Request q = new DownloadManager.Request(Uri.parse(r.url))
                .setTitle("UA Alerts Widget " + r.name)
                .setMimeType("application/vnd.android.package-archive")
                .setDestinationUri(Uri.fromFile(f));
        return dm.enqueue(q);
    }

    /** Opens the system installer for a finished download. */
    static void install(Context c, long downloadId) {
        DownloadManager dm = c.getSystemService(DownloadManager.class);
        Uri uri = dm.getUriForDownloadedFile(downloadId);
        if (uri == null) return;
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }
}
