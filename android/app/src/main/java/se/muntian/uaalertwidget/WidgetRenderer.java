package se.muntian.uaalertwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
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
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.util.HashMap;
import java.util.Map;

/** Draws the widgets from the saved state, and the Quick Settings tile with them; no network here. */
final class WidgetRenderer {
    private static final int SMALL = 0, MEDIUM = 1, WIDE = 2;

    private WidgetRenderer() { }

    static int[] ids(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, AlertWidgetProvider.class));
    }

    static void renderAll(Context c, boolean loading) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(c);
        for (int id : ids(c)) render(c, mgr, id, loading);
        AlertTile.update(c, loading);
    }

    static void render(Context c, AppWidgetManager mgr, int id, boolean loading) {
        Region r = Region.forWidget(c, id);
        if (r == null) {
            mgr.updateAppWidget(id, choose(c, id));
            return;
        }
        Frame f = new Frame(c, r, loading);
        RemoteViews views;
        // Each size gets only what fits it, so no line is ever cut in half.
        // Heights below are what each variant needs, with room for larger system fonts.
        if (Build.VERSION.SDK_INT >= 31) {
            Map<SizeF, RemoteViews> m = new HashMap<>();
            m.put(new SizeF(100f, 40f), f.views(SMALL, 0, 0));
            m.put(new SizeF(100f, 58f), f.views(SMALL, 1, 0));
            m.put(new SizeF(100f, 130f), f.views(MEDIUM, 0, 0));
            m.put(new SizeF(100f, 165f), f.views(MEDIUM, 1, 0));
            m.put(new SizeF(100f, 260f), f.views(MEDIUM, 2, 160));
            m.put(new SizeF(250f, 40f), f.views(SMALL, 0, 250));
            m.put(new SizeF(250f, 58f), f.views(SMALL, 1, 250));
            m.put(new SizeF(250f, 150f), f.views(WIDE, 0, 0));
            m.put(new SizeF(250f, 180f), f.views(WIDE, 1, 330));
            m.put(new SizeF(250f, 205f), f.views(WIDE, 2, 330));
            views = new RemoteViews(m);
        } else {
            // In portrait the widget is min width by max height.
            Bundle opts = mgr.getAppWidgetOptions(id);
            int w = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250);
            int h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110);
            int kind = h < 130 || (w >= 250 && h < 150) ? SMALL : w < 250 ? MEDIUM : WIDE;
            int more;
            if (kind == SMALL) more = h >= 58 ? 1 : 0;
            else if (kind == MEDIUM) more = h >= 260 ? 2 : h >= 165 ? 1 : 0;
            else more = h >= 205 ? 2 : h >= 180 ? 1 : 0;
            views = f.views(kind, more, w);
        }
        mgr.updateAppWidget(id, views);
    }

    /**
     * A widget without a place, when the launcher did not ask for one or is still asking: gray like any unknown state,
     * and a tap opens the picker. The text fits itself to every size.
     */
    private static RemoteViews choose(Context c, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_choose);
        Palette.set(c, v, R.id.bg, "setColorFilter", Palette.UNKNOWN.ground);
        Palette.set(c, v, R.id.title, "setTextColor", Palette.UNKNOWN.ink);
        Intent i = new Intent(c, RegionPickerActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // The widget's id as the request code: each such widget opens the picker for itself.
        v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    /** One widget's data, drawn in as many sizes as needed. */
    private static final class Frame {
        final Context c;
        final Region r;
        final AlertState s;
        final boolean loading;
        /** Nothing is known about now: no data yet, or only old data. */
        final boolean unknown;
        final Palette k;
        /** One bitmap per width: the sizes share them, which keeps the update small. */
        final Map<Integer, Bitmap> bars = new HashMap<>();

        Frame(Context c, Region r, boolean loading) {
            this.c = c;
            this.r = r;
            this.s = AlertState.load(c, r.id);
            this.loading = loading;
            long now = System.currentTimeMillis();
            this.unknown = s.on < 0 || s.old(now);
            this.k = Palette.of(s, now);
        }

        RemoteViews views(int kind, int more, int widthDp) {
            int layout = kind == SMALL ? R.layout.widget_small : kind == MEDIUM ? R.layout.widget_medium : R.layout.widget_wide;
            RemoteViews v = new RemoteViews(c.getPackageName(), layout);
            String place = r.shortName(c);
            String title = AlertText.title(c, s);

            Palette.set(c, v, R.id.bg, "setColorFilter", k.ground);
            // The sign: warning triangle on alert, check in a disc when clear, question mark in a disc without fresh data.
            boolean alert = s.on == 1 && !unknown;
            v.setImageViewResource(R.id.sign_shape, alert ? R.drawable.shape_tri : R.drawable.shape_disc);
            v.setImageViewResource(R.id.sign_glyph, unknown ? R.drawable.glyph_question : alert ? R.drawable.glyph_bang : R.drawable.glyph_check);
            Palette.set(c, v, R.id.sign_shape, "setColorFilter", k.accent);
            Palette.set(c, v, R.id.sign_glyph, "setColorFilter", k.onAccent);
            Palette.set(c, v, R.id.refresh, "setColorFilter", k.soft);

            // The one-line widget leads with the place: the sign and color already say the state.
            v.setTextViewText(R.id.title, kind == SMALL ? place : title);
            Palette.set(c, v, R.id.title, "setTextColor", k.ink);
            String since = loading ? c.getString(R.string.refreshing) : kind == SMALL ? AlertText.sinceShort(c, s)
                    : kind == MEDIUM ? AlertText.sinceMedium(c, s) : AlertText.since(c, s);
            v.setTextViewText(R.id.since, since);
            Palette.set(c, v, R.id.since, "setTextColor", kind == MEDIUM ? k.ink : k.soft);

            String second = AlertText.second(c, s);
            if (kind != SMALL) {
                v.setTextViewText(R.id.city, place);
                Palette.set(c, v, R.id.city, "setTextColor", k.soft);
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
            // Old data leaves the last 24 hours out: the time without data would look like time without alerts.
            boolean day = !unknown && (kind == WIDE ? more >= 1 : more >= 2);
            if (kind == MEDIUM) {
                v.setTextViewText(R.id.day_short, unknown ? "" : AlertText.day(c, s, false));
                // During an alert its level and cause matter more than the count of the day, so that line gets two rows
                // instead (a long one like "Червоний рівень · ракети" would be cut in a 2x2 widget).
                v.setViewVisibility(R.id.day_short, more != 1 || s.on != 0 || unknown ? View.GONE : View.VISIBLE);
                v.setInt(R.id.second, "setMaxLines", s.on == 1 ? 2 : 1);
                if (s.on == 1) v.setTextViewText(R.id.second, second.replace(" · ", "\n"));
                if (more == 0) v.setViewVisibility(R.id.second, View.GONE);
                Palette.set(c, v, R.id.day_short, "setTextColor", k.soft);
            }
            if (kind != SMALL) {
                v.setViewVisibility(R.id.day, day ? View.VISIBLE : View.GONE);
                v.setViewVisibility(R.id.day_axis, kind == WIDE && more < 2 ? View.GONE : View.VISIBLE);
                if (day) {
                    v.setTextViewText(R.id.day_label, AlertText.day(c, s, kind == WIDE));
                    for (int id : new int[]{R.id.day_label, R.id.day_from, R.id.day_to})
                        Palette.set(c, v, id, "setTextColor", k.soft);
                    Palette.set(c, v, R.id.bar_track, "setColorFilter", k.track);
                    Palette.set(c, v, R.id.bar, "setColorFilter", k.accent);
                    v.setImageViewBitmap(R.id.bar, bar(Math.max(100, widthDp - (kind == WIDE ? 36 : 32))));
                }
            }

            // What TalkBack reads for the whole widget, whatever the size shows.
            StringBuilder said = new StringBuilder(place).append(". ").append(title).append(". ").append(since);
            if (!second.isEmpty()) said.append(". ").append(second);
            v.setContentDescription(R.id.root, said);
            v.setOnClickPendingIntent(R.id.root, tapIntent(c));
            return v;
        }

        private Bitmap bar(int widthDp) {
            Bitmap b = bars.get(widthDp);
            if (b == null) {
                float dens = c.getResources().getDisplayMetrics().density;
                b = drawBar(s, Math.round(widthDp * dens), Math.round(12 * dens), System.currentTimeMillis());
                bars.put(widthDp, b);
            }
            return b;
        }
    }

    /** The last 24 hours as white spans on clear, clipped to the bar's round ends; tinted when shown. */
    static Bitmap drawBar(AlertState s, int w, int h, long now) {
        w = Math.max(w, 1);
        h = Math.max(h, 1);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, w, h), h / 2f, h / 2f, Path.Direction.CW);
        cv.clipPath(clip);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        long from = now - AlertState.DAY;
        for (int i = 0; i + 1 < s.spans.length; i += 2) {
            long a = Math.max(s.spans[i], from), e = s.spans[i + 1] == 0 ? now : Math.min(s.spans[i + 1], now);
            if (e <= a) continue;
            float x0 = (a - from) * w / (float) AlertState.DAY, x1 = (e - from) * w / (float) AlertState.DAY;
            if (x1 - x0 < w / 120f) x1 = x0 + w / 120f;
            cv.drawRect(x0, 0, x1, h, p);
        }
        return b;
    }

    private static PendingIntent tapIntent(Context c) {
        Intent i = new Intent(c, AlertWidgetProvider.class).setAction(AlertWidgetProvider.ACTION_REFRESH);
        return PendingIntent.getBroadcast(c, 2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
