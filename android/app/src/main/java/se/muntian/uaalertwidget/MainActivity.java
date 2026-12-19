package se.muntian.uaalertwidget;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;
import android.view.View;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView status;
    private Button place, battery, update;
    private Updater.Release release;
    private long downloadId = -1;
    private final BroadcastReceiver done = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -2) == downloadId) {
                update.setEnabled(true);
                Updater.install(MainActivity.this, downloadId);
            }
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad * 2, pad, pad);

        TextView head = new TextView(this);
        head.setText("prod".equals(BuildConfig.ENV) ? "UA Alerts Widget" : "UA Alerts Widget · " + BuildConfig.ENV);
        head.setTextSize(24);
        head.setTypeface(head.getTypeface(), android.graphics.Typeface.BOLD);
        col.addView(head);

        status = new TextView(this);
        status.setTextSize(18);
        status.setPadding(0, pad, 0, pad);
        col.addView(status);

        update = new Button(this);
        update.setAllCaps(false);
        update.setVisibility(View.GONE);
        update.setOnClickListener(v -> installUpdate());
        col.addView(update);

        place = new Button(this);
        place.setAllCaps(false);
        place.setOnClickListener(v -> startActivity(new Intent(this, RegionPickerActivity.class).putExtra(RegionPickerActivity.EXTRA_ALL, true)));
        col.addView(place);

        Button refresh = new Button(this);
        refresh.setText(R.string.refresh_now);
        refresh.setOnClickListener(v -> refresh());
        col.addView(refresh);

        Button pin = new Button(this);
        pin.setText(R.string.add_widget);
        pin.setOnClickListener(v -> {
            AppWidgetManager m = getSystemService(AppWidgetManager.class);
            if (m.isRequestPinAppWidgetSupported())
                m.requestPinAppWidget(new ComponentName(this, AlertWidgetProvider.class), null, null);
        });
        col.addView(pin);

        battery = new Button(this);
        battery.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        col.addView(battery);

        TextView help = new TextView(this);
        help.setPadding(0, pad, 0, 0);
        help.setText(getString(R.string.help, BuildConfig.VERSION_NAME));
        col.addView(help);

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        int flags = Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_EXPORTED : 0;
        registerReceiver(done, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), flags);

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Region r = Region.byDefault(this);
        place.setText(getString(R.string.place_button, r.shortName(this)));
        show(AlertState.load(this, r.id));
        PowerManager pm = getSystemService(PowerManager.class);
        boolean free = pm.isIgnoringBatteryOptimizations(getPackageName());
        battery.setEnabled(!free);
        battery.setText(free ? R.string.battery_ok : R.string.battery_ask);
        refresh();
        checkUpdate();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(done);
        super.onDestroy();
    }

    private void checkUpdate() {
        if (!Updater.enabled()) return;
        new Thread(() -> {
            Updater.Release r = null;
            try { r = Updater.check(getApplicationContext()); } catch (Exception ignored) { }
            final Updater.Release found = r;
            runOnUiThread(() -> {
                release = found;
                update.setVisibility(found == null ? View.GONE : View.VISIBLE);
                if (found != null && downloadId < 0) update.setText(getString(R.string.update_button, found.name));
            });
        }).start();
    }

    private void installUpdate() {
        if (release == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            android.widget.Toast.makeText(this, R.string.update_allow, android.widget.Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        downloadId = Updater.download(this, release);
        update.setEnabled(false);
        update.setText(R.string.update_downloading);
    }

    private void refresh() {
        status.setText(R.string.refreshing);
        new Thread(() -> {
            AlertWidgetProvider.refreshNow(getApplicationContext());
            runOnUiThread(() -> show(AlertState.load(this, Region.byDefault(this).id)));
        }).start();
    }

    private void show(AlertState s) {
        StringBuilder t = new StringBuilder(s.title(this));
        for (String line : new String[]{s.sinceLine(this), s.second(this), s.on >= 0 ? s.dayLine(this, true) : "",
                s.checked > 0 ? getString(R.string.updated, AlertState.when(this, s.checked)) : ""})
            if (!line.isEmpty()) t.append('\n').append(line);
        status.setText(t);
        status.setTextColor(s.on == 1 ? 0xFFB3261E : 0xFF012333);
    }
}
