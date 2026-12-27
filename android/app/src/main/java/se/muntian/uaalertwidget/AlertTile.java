package se.muntian.uaalertwidget;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

import java.util.List;

/**
 * The Quick Settings tile: the state of one place, from the same saved state as the widgets
 * and by the same rules. Android picks a tile's colors, so there is no red, amber or gray of our own: the icon and the
 * words carry the state, and only an alert is highlighted.
 *
 * <p>It is an "active" tile: Android keeps showing what the app last sent, so every redraw of the widgets, a push's
 * included, sends the tile anew, and old data turns into a question mark at the same check as on the widgets. The other
 * kind, which Android asks each time the shade opens, does not work on a phone with many apps' tiles: Android runs only
 * three at a time and takes turns, so the tile waited for seconds and lost its turn while the shade was still open.
 */
public class AlertTile extends TileService {
    /** The same look is sent again after this long, in case Android's side of the tile was restarted and lost it. */
    private static final long AGAIN = Refresher.EVERY - AlertState.MIN;

    /** The tile while Android listens to it (after a request to draw or a tap), else null. */
    private static AlertTile listening;

    // ---------- is there a tile ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("tile", Context.MODE_PRIVATE);
    }

    static boolean added(Context c) {
        return prefs(c).getBoolean("added", false);
    }

    /** Whether there is a tile with a place to show, so refreshes must go on without widgets and notifications too. */
    static boolean watches(Context c) {
        return added(c) && place(c) != null;
    }

    /** The place chosen for the tile while the app still watches it, else the first in the app's list; null without any. */
    static Region place(Context c) {
        return place(Places.all(c), prefs(c).getString("place", null));
    }

    /** Pure, for tests. */
    static Region place(List<Region> all, String chosen) {
        for (Region r : all) if (r.id.equals(chosen)) return r;
        return all.isEmpty() ? null : all.get(0);
    }

    static void choose(Context c, String regionId) {
        prefs(c).edit().putString("place", regionId).apply();
    }

    static void setAdded(Context c, boolean added) {
        prefs(c).edit().putBoolean("added", added).apply();
    }

    @Override
    public void onTileAdded() {
        setAdded(this, true);
        Refresher.schedule(this);
        if (place(this) != null) refresh();
    }

    @Override
    public void onTileRemoved() {
        setAdded(this, false);
        if (!Refresher.wanted(this)) Refresher.cancel(this);
    }

    // ---------- Android's calls ----------

    /** No request for data here: its redraw would ask to listen again, without end while there is no connection. */
    @Override
    public void onStartListening() {
        synchronized (AlertTile.class) {
            listening = this;
            draw(false);
        }
        if (!added(this)) onTileAdded();  // a tile from a backup, or its first call was lost
    }

    @Override
    public void onStopListening() {
        synchronized (AlertTile.class) {
            if (listening == this) listening = null;
        }
    }

    @Override
    public void onDestroy() {
        synchronized (AlertTile.class) {
            if (listening == this) listening = null;
        }
        super.onDestroy();
    }

    /** A tap refreshes, as on the widget; without a place it opens the app to choose one. */
    @Override
    public void onClick() {
        if (place(this) != null) refresh();
        else openApp();
    }

    /** The same as a tap on the widget, which also knows the way around Battery Saver ({@link RefreshJob}). */
    private void refresh() {
        sendBroadcast(new Intent(this, AlertWidgetProvider.class).setAction(AlertWidgetProvider.ACTION_REFRESH));
    }

    @SuppressWarnings("deprecation")  // the only way before Android 14, and not allowed from it on
    private void openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 5, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }

    // ---------- drawing ----------

    /**
     * Sends the saved state to Android, at once if it is listening, else by asking it to listen. "Refreshing" is only
     * for the one who tapped the tile and looks at it. Asks even when the app knows of no tile: without one Android
     * ignores it, and there may be one the app forgot, when its data was cleared.
     */
    static void update(Context c, boolean loading) {
        synchronized (AlertTile.class) {
            if (listening != null) {
                listening.draw(loading);
                return;
            }
        }
        if (loading) return;
        SharedPreferences p = prefs(c);
        long since = System.currentTimeMillis() - p.getLong("at", 0);
        if (since >= 0 && since < AGAIN && new Look(c, false).key().equals(p.getString("shown", null))) return;
        try {
            requestListeningState(c, new ComponentName(c, AlertTile.class));
        } catch (RuntimeException e) {  // Android 13 refuses it while another user of the phone is active
            Log.w("UAAW", "tile: " + e);
        }
    }

    /** What the tile shows. */
    private static final class Look {
        final String name, line;
        /** What TalkBack reads after the name. */
        final String said;
        final int icon;
        final boolean on;

        Look(Context c, boolean loading) {
            Region r = place(c);
            String mark = c.getString(R.string.tile_mark);
            name = (mark.isEmpty() ? "" : mark + " · ") + (r == null ? c.getString(R.string.tile_name) : r.shortName(c));
            if (r == null) {
                line = said = c.getString(R.string.pick_title);
                icon = R.drawable.ic_tile_unknown;
                on = false;
                return;
            }
            AlertState s = AlertState.load(c, r.id);
            long now = System.currentTimeMillis();
            line = loading ? c.getString(R.string.refreshing) : AlertText.tile(c, s);
            icon = icon(s, now);
            on = alert(s, now);
            String second = AlertText.second(c, s);
            said = AlertText.title(c, s) + ". " + (loading ? line : AlertText.since(c, s)) + (second.isEmpty() ? "" : ". " + second);
        }

        String key() {
            return name + '|' + line + '|' + icon + '|' + on + '|' + said;
        }
    }

    /** An alert is on now, as far as the app knows; old data says nothing about now. Pure, for tests. */
    static boolean alert(AlertState s, long now) {
        return s.on == 1 && !s.old(now);
    }

    /** The widget's sign: a triangle on alert, a check when clear, a question mark without fresh data. Pure, for tests. */
    static int icon(AlertState s, long now) {
        if (s.on < 0 || s.old(now)) return R.drawable.ic_tile_unknown;
        return alert(s, now) ? R.drawable.ic_notify_alert : R.drawable.ic_tile_clear;
    }

    private void draw(boolean loading) {
        Tile t = getQsTile();
        if (t == null) return;
        Look k = new Look(this, loading);
        t.setIcon(Icon.createWithResource(this, k.icon));
        // Never "unavailable", though it is gray: Android ignores taps on such a tile, and a tap is what brings new data.
        t.setState(k.on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            t.setLabel(k.name);
            t.setSubtitle(k.line);
        } else {
            t.setLabel(k.line + " · " + k.name);  // one text before Android 10: the state first, in case it is cut
        }
        if (Build.VERSION.SDK_INT >= 30) {
            t.setContentDescription(k.name);
            t.setStateDescription(k.said);
        } else {
            t.setContentDescription(k.name + ". " + k.said);
        }
        t.updateTile();
        prefs(this).edit().putString("shown", k.key()).putLong("at", System.currentTimeMillis()).apply();
    }
}
