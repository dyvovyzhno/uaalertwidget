package se.muntian.uaalertwidget;

import android.app.Activity;
import android.app.DownloadManager;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.Gravity;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** The app screen: the default place's state in the widget's colors, settings, and app updates. */
public class MainActivity extends Activity {
    /** How often opening the app may ask GitHub for a new version. */
    private static final long UPDATE_CHECK_EVERY = 2 * 60_000L;

    private float dens;
    private GradientDrawable cardBg;
    private TextView cardPlace, cardTitle, cardLines;
    private ImageView barTrack, bar;
    private Button place, battery, update, notify, sound, checkUpdates;

    private final BroadcastReceiver downloaded = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (!Updater.isOurs(c, i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1))) return;
            showUpdate();
            if (Updater.downloadState(c) == Updater.Download.DONE) Updater.install(MainActivity.this);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dens = getResources().getDisplayMetrics().density;
        int pad = dp(20);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad * 2, pad, pad);

        TextView head = new TextView(this);
        head.setText("prod".equals(BuildConfig.ENV) ? "UA Alerts Widget" : "UA Alerts Widget · " + BuildConfig.ENV);
        head.setTextSize(24);
        head.setTypeface(head.getTypeface(), Typeface.BOLD);
        col.addView(head);

        col.addView(card(), margins(0, pad, 0, pad));

        update = button(v -> onUpdateClick());
        update.setVisibility(View.GONE);
        col.addView(update);

        place = button(v -> startActivity(new Intent(this, RegionPickerActivity.class).putExtra(RegionPickerActivity.EXTRA_ALL, true)));
        col.addView(place);

        notify = button(v -> onNotifyClick());
        col.addView(notify);

        sound = button(v -> {
            Notifier.setSound(this, !Notifier.sound(this));
            showNotify();
        });
        col.addView(sound);

        Button refresh = button(v -> refresh());
        refresh.setText(R.string.refresh_now);
        col.addView(refresh);

        Button pin = button(v -> {
            AppWidgetManager m = getSystemService(AppWidgetManager.class);
            if (m.isRequestPinAppWidgetSupported())
                m.requestPinAppWidget(new ComponentName(this, AlertWidgetProvider.class), null, null);
        });
        pin.setText(R.string.add_widget);
        col.addView(pin);

        battery = button(v -> startActivity(new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        col.addView(battery);

        TextView help = new TextView(this);
        help.setPadding(0, pad, 0, 0);
        help.setText(getString(R.string.help, BuildConfig.VERSION_NAME));
        col.addView(help);

        if (Updater.enabled()) {
            checkUpdates = small(R.string.update_check, v -> checkUpdatesNow());
            col.addView(checkUpdates, smallParams());
        }
        col.addView(small(R.string.licenses, v -> showLicenses()), smallParams());

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);

        Updater.cleanup(this);
        // Alert notifications need this on Android 13+: ask once, on first start.
        if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed() && !getPreferences(MODE_PRIVATE).getBoolean("asked_notify", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notify", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    /** A card in the widget's colors: place, state, details and the 24-hour bar. */
    private View card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(16));
        cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(24));
        card.setBackground(cardBg);

        cardPlace = new TextView(this);
        cardPlace.setTextSize(15);
        card.addView(cardPlace);
        cardTitle = new TextView(this);
        cardTitle.setTextSize(26);
        cardTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(cardTitle);
        cardLines = new TextView(this);
        cardLines.setTextSize(16);
        cardLines.setLineSpacing(0, 1.15f);
        card.addView(cardLines);

        FrameLayout box = new FrameLayout(this);
        barTrack = new ImageView(this);
        barTrack.setImageResource(R.drawable.bar_track);
        barTrack.setScaleType(ImageView.ScaleType.FIT_XY);
        box.addView(barTrack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bar = new ImageView(this);
        bar.setScaleType(ImageView.ScaleType.FIT_XY);
        box.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(box, margins(0, dp(12), 0, 0, dp(12)));
        return card;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Region r = Region.byDefault(this);
        place.setText(getString(R.string.place_button, r.shortName(this)));
        show(r, AlertState.load(this, r.id), false);
        PowerManager pm = getSystemService(PowerManager.class);
        boolean free = pm.isIgnoringBatteryOptimizations(getPackageName());
        battery.setEnabled(!free);
        battery.setText(free ? R.string.battery_ok : R.string.battery_ask);
        showNotify();
        refresh();

        registerReceiver(downloaded, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_EXPORTED : 0);
        showUpdate();
        if (Updater.enabled() && System.currentTimeMillis() - Updater.lastCheck(this) > UPDATE_CHECK_EVERY) {
            Context app = getApplicationContext();
            new Thread(() -> {
                try {
                    Updater.check(app);
                } catch (Exception ignored) {
                }
                runOnUiThread(this::showUpdate);
            }, "update-check").start();
        }
    }

    @Override
    protected void onPause() {
        unregisterReceiver(downloaded);
        super.onPause();
    }

    private void refresh() {
        Context app = getApplicationContext();
        Region r = Region.byDefault(this);
        show(r, AlertState.load(this, r.id), true);
        new Thread(() -> {
            Refresher.refresh(app);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                Region now = Region.byDefault(this);
                show(now, AlertState.load(this, now.id), false);
            });
        }, "refresh").start();
    }

    private void show(Region r, AlertState s, boolean loading) {
        Palette k = Palette.of(s);
        cardBg.setColor(Palette.pick(this, k.ground));
        cardPlace.setText(r.shortName(this));
        cardPlace.setTextColor(Palette.pick(this, k.soft));
        cardTitle.setText(AlertText.title(this, s));
        cardTitle.setTextColor(Palette.pick(this, k.ink));

        StringBuilder t = new StringBuilder(loading ? getString(R.string.refreshing) : AlertText.since(this, s));
        for (String line : new String[]{AlertText.second(this, s), s.on >= 0 ? AlertText.day(this, s, true) : "",
                s.checked > 0 && !loading ? getString(R.string.updated, AlertText.when(this, s.checked)) : ""})
            if (!line.isEmpty()) t.append('\n').append(line);
        cardLines.setText(t);
        cardLines.setTextColor(Palette.pick(this, k.ink));

        barTrack.setColorFilter(Palette.pick(this, k.track));
        bar.setColorFilter(Palette.pick(this, k.accent));
        bar.post(() -> {
            if (bar.getWidth() > 0) bar.setImageBitmap(WidgetRenderer.drawBar(s, bar.getWidth(), bar.getHeight(), System.currentTimeMillis()));
        });
    }

    /** Everything by others in the app (assets/licenses.txt), with the license texts. */
    private void showLicenses() {
        String text;
        try (java.io.InputStream in = getAssets().open("licenses.txt")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            text = out.toString("UTF-8");
        } catch (java.io.IOException e) {
            return;
        }
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextIsSelectable(true);
        tv.setPadding(pad, pad / 2, pad, pad / 2);
        android.text.util.Linkify.addLinks(tv, android.text.util.Linkify.WEB_URLS);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.licenses)
                .setView(sv)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // ---------- alert notifications ----------

    private boolean notificationsAllowed() {
        return getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
    }

    private void showNotify() {
        boolean on = Notifier.enabled(this) && notificationsAllowed();
        notify.setText(on ? R.string.notify_on : R.string.notify_off);
        sound.setText(Notifier.sound(this) ? R.string.sound_on : R.string.sound_off);
        sound.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void onNotifyClick() {
        if (!notificationsAllowed()) {
            if (Build.VERSION.SDK_INT >= 33 && shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS")) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            } else {
                Toast.makeText(this, R.string.notify_blocked, Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
            Notifier.setEnabled(this, true);
            return;
        }
        Notifier.setEnabled(this, !Notifier.enabled(this));
        showNotify();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        showNotify();
    }

    // ---------- app updates ----------

    /** A small text button, for the less used actions at the bottom. */
    private Button small(int text, View.OnClickListener l) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setOnClickListener(l);
        return b;
    }

    private static LinearLayout.LayoutParams smallParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.START;
        return lp;
    }

    /** Asks GitHub now, whenever it was asked last, and says what it found. */
    private void checkUpdatesNow() {
        checkUpdates.setEnabled(false);
        checkUpdates.setText(R.string.update_checking);
        Context app = getApplicationContext();
        new Thread(() -> {
            String msg;
            try {
                Updater.Release r = Updater.check(app);
                msg = r == null ? getString(R.string.update_latest, BuildConfig.VERSION_NAME) : null;
            } catch (Exception e) {
                msg = getString(R.string.update_check_failed);
            }
            String m = msg;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                checkUpdates.setEnabled(true);
                checkUpdates.setText(R.string.update_check);
                showUpdate();
                if (m != null) Toast.makeText(this, m, Toast.LENGTH_LONG).show();
            });
        }, "update-check").start();
    }

    private void showUpdate() {
        Updater.Release r = Updater.known(this);
        update.setVisibility(r == null ? View.GONE : View.VISIBLE);
        if (r == null) return;
        Updater.Download d = Updater.downloadState(this);
        update.setEnabled(d != Updater.Download.RUNNING);
        update.setText(d == Updater.Download.RUNNING ? getString(R.string.update_downloading)
                : d == Updater.Download.FAILED ? getString(R.string.update_failed, r.name)
                : getString(R.string.update_button, r.name));
    }

    private void onUpdateClick() {
        Updater.Release r = Updater.known(this);
        if (r == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            // Android asks once per app: allow installs from here, then come back and tap again.
            Toast.makeText(this, R.string.update_allow, Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (Updater.downloadState(this) == Updater.Download.DONE && Updater.install(this)) return;
        Updater.download(this, r);
        showUpdate();
    }

    // ---------- small helpers ----------

    private int dp(int v) {
        return Math.round(v * dens);
    }

    private Button button(View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private static LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(l, t, r, b);
        return p;
    }

    private static LinearLayout.LayoutParams margins(int l, int t, int r, int b, int height) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
        p.setMargins(l, t, r, b);
        return p;
    }
}
