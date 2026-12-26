package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.widget.RemoteViews;

/** Day and night colors, the same as the Claude widget: calm sky, red alert, amber for drones; gray when nothing is known. */
final class Palette {
    final int[] ground, ink, soft, accent, onAccent, track;

    private Palette(String[] g, String[] i, String[] s, String[] a, String[] o, String[] t) {
        ground = pair(g); ink = pair(i); soft = pair(s); accent = pair(a); onAccent = pair(o); track = pair(t);
    }

    private static int[] pair(String[] p) {
        return new int[]{Color.parseColor(p[0]), Color.parseColor(p[1])};
    }

    private static String[] p(String day, String night) {
        return new String[]{day, night};
    }

    static final Palette CLEAR = new Palette(p("#A5DDFE", "#012A3E"), p("#012333", "#E5F4FE"), p("#204E66", "#A5C0CF"),
            p("#024E6E", "#85D2FE"), p("#FFFFFF", "#012A3E"), p("#83B6D3", "#3A5D6E"));
    static final Palette RED = new Palette(p("#FFD7D1", "#4D0F0B"), p("#3A0603", "#FFEDEA"), p("#6E2A23", "#F2BDB5"),
            p("#B3261E", "#FF8A7E"), p("#FFFFFF", "#4D0F0B"), p("#E9A399", "#7E3A32"));
    static final Palette AMBER = new Palette(p("#FFE18A", "#3D2E00"), p("#2B2000", "#FFF3CC"), p("#5C4A00", "#E8D18F"),
            p("#6B4E00", "#FFC933"), p("#FFFFFF", "#3D2E00"), p("#E3BD4E", "#6E5A1E"));

    static final Palette UNKNOWN = new Palette(p("#E2E5E8", "#41484F"), p("#1B1F23", "#EEF1F4"), p("#474D54", "#C8CED4"),
            p("#5A626A", "#AEB6BE"), p("#FFFFFF", "#2B2F33"), p("#BCC2C8", "#6A727A"));

    /** The colors of the state now; old data has no color of its own, or it would pass for the current state. */
    static Palette of(AlertState s, long now) {
        if (s.on < 0 || s.old(now)) return UNKNOWN;
        if (s.on == 0) return CLEAR;
        return "AIR".equals(s.kind) && "Yellow".equals(s.level) ? AMBER : RED;
    }

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** The day or night color for an ordinary view. */
    static int pick(Context c, int[] color) {
        return night(c) ? color[1] : color[0];
    }

    /** Sets a color that follows the phone's light or dark theme (on Android 12+ even without a redraw). */
    static void set(Context c, RemoteViews v, int id, String method, int[] color) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setColorInt(id, method, color[0], color[1]);
        } else {
            v.setInt(id, method, pick(c, color));
        }
    }
}
