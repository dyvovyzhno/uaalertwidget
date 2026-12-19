package se.muntian.uaalertwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class AlertWidgetProvider extends AppWidgetProvider {
    static final String ACTION_REFRESH = "se.muntian.uaalertwidget.REFRESH";
    static final String ACTION_TICK = "se.muntian.uaalertwidget.TICK";
    static final long EVERY = 5 * 60_000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (ACTION_REFRESH.equals(a) || ACTION_TICK.equals(a)) {
            if (ACTION_REFRESH.equals(a)) renderAll(context, true);
            refreshAsync(context);
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] ids) {
        renderAll(context, false);
        refreshAsync(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager mgr, int id, Bundle opts) {
        render(context, mgr, id, false);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        for (int id : ids) Region.forget(context, id);
    }

    @Override
    public void onEnabled(Context context) {
        schedule(context);
    }

    @Override
    public void onDisabled(Context context) {
        context.getSystemService(AlarmManager.class).cancel(tickIntent(context));
    }

    // ---------- refresh ----------

    private void refreshAsync(Context context) {
        final PendingResult pr = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                refreshNow(app);
            } finally {
                pr.finish();
            }
        }).start();
    }

    /** Blocking: fetches every place in use, saves, redraws all widgets, schedules the next tick. */
    static synchronized void refreshNow(Context c) {
        Map<String, Region> places = new LinkedHashMap<>();
        Region def = Region.byDefault(c);
        places.put(def.id, def);
        for (int id : ids(c)) {
            Region r = Region.forWidget(c, id);
            places.put(r.id, r);
        }
        JSONArray active = null;
        try {
            active = AlertState.fetchActive();
        } catch (Exception ignored) {
        }
        for (Region r : places.values()) {
            if (Region.englishName(c, r.id) == null) {
                try {
                    JSONArray one = new JSONArray(AlertState.get(AlertState.API + "alerts/" + r.id));
                    Region.setEnglishName(c, r.id, one.getJSONObject(0).optString("regionEngName", ""));
                } catch (Exception ignored) {
                }
            }
            AlertState s;
            try {
                if (active == null) throw new Exception("offline");
                s = AlertState.compute(r, active);
            } catch (Exception e) {
                s = AlertState.load(c, r.id);
                s.failed = true;
            }
            s.save(c, r.id);
        }
        renderAll(c, false);
        schedule(c);
        Updater.dailyCheck(c);
    }

    static void schedule(Context c) {
        if (ids(c).length == 0) return;
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + EVERY, tickIntent(c));
    }

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, AlertWidgetProvider.class).setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent tapIntent(Context c) {
        Intent i = new Intent(c, AlertWidgetProvider.class).setAction(ACTION_REFRESH);
        return PendingIntent.getBroadcast(c, 2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ---------- drawing ----------

    static int[] ids(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, AlertWidgetProvider.class));
    }

    static void renderAll(Context c, boolean loading) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(c);
        for (int id : ids(c)) render(c, mgr, id, loading);
    }

    static void render(Context c, AppWidgetManager mgr, int id, boolean loading) {
        Region r = Region.forWidget(c, id);
        AlertState s = AlertState.load(c, r.id);
        Bundle opts = mgr.getAppWidgetOptions(id);
        RemoteViews views;
        // Each size gets only what fits it, so no line is ever cut in half.
        // Heights below are what each variant needs, with room for larger system fonts.
        if (Build.VERSION.SDK_INT >= 31) {
            Map<SizeF, RemoteViews> m = new HashMap<>();
            m.put(new SizeF(100f, 40f), views(c, r, s, loading, SMALL, 0, 0));
            m.put(new SizeF(100f, 58f), views(c, r, s, loading, SMALL, 1, 0));
            m.put(new SizeF(100f, 130f), views(c, r, s, loading, MEDIUM, 0, 0));
            m.put(new SizeF(100f, 165f), views(c, r, s, loading, MEDIUM, 1, 0));
            m.put(new SizeF(100f, 260f), views(c, r, s, loading, MEDIUM, 2, 160));
            m.put(new SizeF(250f, 40f), views(c, r, s, loading, SMALL, 0, 250));
            m.put(new SizeF(250f, 58f), views(c, r, s, loading, SMALL, 1, 250));
            m.put(new SizeF(250f, 150f), views(c, r, s, loading, WIDE, 0, 0));
            m.put(new SizeF(250f, 180f), views(c, r, s, loading, WIDE, 1, 330));
            m.put(new SizeF(250f, 205f), views(c, r, s, loading, WIDE, 2, 330));
            views = new RemoteViews(m);
        } else {
            // In portrait the widget is min width by max height.
            int w = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250);
            int h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110);
            if (w < 250) {
                views = h >= 260 ? views(c, r, s, loading, MEDIUM, 2, w) : h >= 165 ? views(c, r, s, loading, MEDIUM, 1, w)
                        : h >= 130 ? views(c, r, s, loading, MEDIUM, 0, w) : views(c, r, s, loading, SMALL, h >= 58 ? 1 : 0, w);
            } else {
                views = h >= 205 ? views(c, r, s, loading, WIDE, 2, w) : h >= 180 ? views(c, r, s, loading, WIDE, 1, w)
                        : h >= 150 ? views(c, r, s, loading, WIDE, 0, w) : views(c, r, s, loading, SMALL, h >= 58 ? 1 : 0, w);
            }
        }
        mgr.updateAppWidget(id, views);
    }

    private static final int SMALL = 0, MEDIUM = 1, WIDE = 2;

    private static RemoteViews views(Context c, Region r, AlertState s, boolean loading, int kind, int more, int widthDp) {
        int layout = kind == SMALL ? R.layout.widget_small : kind == MEDIUM ? R.layout.widget_medium : R.layout.widget_wide;
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        Palette k = Palette.of(s);

        Palette.set(c, v, R.id.bg, "setColorFilter", k.ground);
        // The sign: warning triangle on alert, check in a disc when clear, plain disc with no data.
        v.setImageViewResource(R.id.sign_shape, s.on == 1 ? R.drawable.shape_tri : R.drawable.shape_disc);
        v.setImageViewResource(R.id.sign_glyph, s.on == 1 ? R.drawable.glyph_bang : R.drawable.glyph_check);
        v.setViewVisibility(R.id.sign_glyph, s.on < 0 ? View.GONE : View.VISIBLE);
        Palette.set(c, v, R.id.sign_shape, "setColorFilter", s.on < 0 ? k.track : k.accent);
        Palette.set(c, v, R.id.sign_glyph, "setColorFilter", k.onAccent);
        Palette.set(c, v, R.id.refresh, "setColorFilter", k.soft);

        // The one-line widget leads with the place: the sign and color already say the state.
        v.setTextViewText(R.id.title, kind == SMALL ? r.shortName(c) : s.title(c));
        Palette.set(c, v, R.id.title, "setTextColor", k.ink);
        v.setTextViewText(R.id.since, loading ? c.getString(R.string.refreshing) : kind == SMALL ? s.sinceShort(c) : s.sinceLine(c));
        Palette.set(c, v, R.id.since, "setTextColor", kind == MEDIUM ? k.ink : k.soft);

        if (kind != SMALL) {
            v.setTextViewText(R.id.city, r.shortName(c));
            Palette.set(c, v, R.id.city, "setTextColor", k.soft);
            String second = s.second(c);
            v.setTextViewText(R.id.second, second);
            v.setViewVisibility(R.id.second, second.isEmpty() ? View.GONE : View.VISIBLE);
            Palette.set(c, v, R.id.second, "setTextColor", k.soft);
        }
        if (kind == WIDE) Palette.set(c, v, R.id.loc, "setColorFilter", k.ink);
        if (kind == SMALL) {
            v.setViewVisibility(R.id.since, more >= 1 ? View.VISIBLE : View.GONE);
            // Room for the place name: the whole widget refreshes on tap anyway.
            v.setViewVisibility(R.id.refresh, widthDp >= 250 ? View.VISIBLE : View.GONE);
        }
        boolean day = kind == WIDE ? more >= 1 : more >= 2;
        if (kind == MEDIUM) {
            v.setTextViewText(R.id.day_short, s.on < 0 ? "" : s.dayLine(c, false));
            v.setViewVisibility(R.id.day_short, more != 1 || s.on < 0 ? View.GONE : View.VISIBLE);
            if (more == 0) v.setViewVisibility(R.id.second, View.GONE);
            Palette.set(c, v, R.id.day_short, "setTextColor", k.soft);
        }
        if (kind != SMALL) {
            v.setViewVisibility(R.id.day, day ? View.VISIBLE : View.GONE);
            v.setViewVisibility(R.id.day_axis, kind == WIDE && more < 2 ? View.GONE : View.VISIBLE);
            if (day) {
                v.setTextViewText(R.id.day_label, s.dayLine(c, kind == WIDE));
                for (int id : new int[]{R.id.day_label, R.id.day_from, R.id.day_to})
                    Palette.set(c, v, id, "setTextColor", k.soft);
                Palette.set(c, v, R.id.bar_track, "setColorFilter", k.track);
                Palette.set(c, v, R.id.bar, "setColorFilter", k.accent);
                float dens = c.getResources().getDisplayMetrics().density;
                int w = Math.max(100, widthDp - (kind == WIDE ? 36 : 32));
                v.setImageViewBitmap(R.id.bar, bar(s, Math.round(w * dens), Math.round(12 * dens)));
            }
        }
        v.setOnClickPendingIntent(R.id.root, tapIntent(c));
        return v;
    }

    /** The last 24 hours as white spans on clear, clipped to the bar's round ends; tinted when shown. */
    private static Bitmap bar(AlertState s, int w, int h) {
        Bitmap b = Bitmap.createBitmap(Math.max(w, 1), Math.max(h, 1), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, w, h), h / 2f, h / 2f, Path.Direction.CW);
        cv.clipPath(clip);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        long now = System.currentTimeMillis(), from = now - AlertState.DAY;
        for (int i = 0; i + 1 < s.spans.length; i += 2) {
            long a = Math.max(s.spans[i], from), e = s.spans[i + 1] == 0 ? now : Math.min(s.spans[i + 1], now);
            if (e <= a) continue;
            float x0 = (a - from) * w / (float) AlertState.DAY, x1 = (e - from) * w / (float) AlertState.DAY;
            if (x1 - x0 < w / 120f) x1 = x0 + w / 120f;
            cv.drawRect(x0, 0, x1, h, p);
        }
        return b;
    }
}
