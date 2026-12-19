package se.muntian.uaalertwidget;

import android.app.Activity;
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
    private Button place, battery;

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

        place = new Button(this);
        place.setAllCaps(false);
        place.setOnClickListener(v -> startActivity(new Intent(this, RegionPickerActivity.class).putExtra(RegionPickerActivity.EXTRA_ALL, true)));
        col.addView(place);

        Button refresh = new Button(this);
        refresh.setText("Оновити зараз");
        refresh.setOnClickListener(v -> refresh());
        col.addView(refresh);

        Button pin = new Button(this);
        pin.setText("Додати віджет на головний екран");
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
        help.setText("Віджет оновлюється приблизно кожні 5 хвилин. Натисніть на віджет, щоб оновити одразу.\n\n"
                + "Громаду можна обрати для всіх віджетів тут або для кожного окремо: під час додавання віджета "
                + "чи в його налаштуваннях (довге натискання → Налаштування, якщо лаунчер це підтримує).\n\n"
                + "Тривога в громаді враховує тривоги її району та області.\n\n"
                + "Щоб Android не пригальмовував оновлення, натисніть «Дозволити оновлення у фоні» "
                + "(або в налаштуваннях застосунку виберіть Батарея → Без обмежень).\n\n"
                + "Дані: siren.pp.ua (дзеркало «Повітряної тривоги»).\n\nВерсія " + BuildConfig.VERSION_NAME);
        col.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Region r = Region.byDefault(this);
        place.setText("Громада: " + r.shortName() + "  (змінити)");
        show(AlertState.load(this, r.id));
        PowerManager pm = getSystemService(PowerManager.class);
        boolean free = pm.isIgnoringBatteryOptimizations(getPackageName());
        battery.setEnabled(!free);
        battery.setText(free ? "Оновлення у фоні дозволено ✓" : "Дозволити оновлення у фоні");
        refresh();
    }

    private void refresh() {
        status.setText("Оновлення…");
        new Thread(() -> {
            AlertWidgetProvider.refreshNow(getApplicationContext());
            runOnUiThread(() -> show(AlertState.load(this, Region.byDefault(this).id)));
        }).start();
    }

    private void show(AlertState s) {
        StringBuilder t = new StringBuilder(s.title());
        for (String line : new String[]{s.sinceLine(), s.second(), s.on >= 0 ? s.dayLine(true) : "",
                s.checked > 0 ? "Оновлено " + AlertState.when(s.checked) : ""})
            if (!line.isEmpty()) t.append('\n').append(line);
        status.setText(t);
        status.setTextColor(s.on == 1 ? 0xFFB3261E : 0xFF012333);
    }
}
