package se.muntian.uaalertwidget;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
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

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.util.List;

/** The app screen: every watched place in the widget's colors with its notification setting, other settings, app updates. */
public class MainActivity extends Activity {
    /** How often opening the app may ask GitHub for a new version. */
    private static final long UPDATE_CHECK_EVERY = 2 * 60_000L;
    /** What the picker was opened for: a new user's first place, or one more. */
    private static final int FIRST_PLACE = 1, ONE_MORE = 2;

    private float dens;
    private LinearLayout list;
    private TextView updated;
    private Button battery, update, notifyBlocked, checkUpdates, tile;
    private SwipeRefreshLayout pull;
    private boolean loading;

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

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list, margins(0, pad, 0, 0));
        updated = new TextView(this);
        updated.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        updated.setPadding(dp(4), 0, 0, dp(8));
        col.addView(updated);

        Button add = button(v -> pickPlace());
        add.setText(R.string.places_add);
        col.addView(add);

        update = button(v -> onUpdateClick());
        update.setVisibility(View.GONE);
        col.addView(update);

        notifyBlocked = button(v -> onNotifyBlockedClick());
        notifyBlocked.setText(R.string.notify_blocked_button);
        col.addView(notifyBlocked);

        Button notifySettings = button(v -> openNotificationSettings(null));
        notifySettings.setText(R.string.notify_settings);
        col.addView(notifySettings);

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

        tile = button(v -> {
            if (AlertTile.added(this)) chooseTilePlace();
            else addTile();
        });
        col.addView(tile);

        battery = button(v -> startActivity(new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        col.addView(battery);

        TextView help = new TextView(this);
        help.setPadding(0, pad, 0, 0);
        help.setText(R.string.help);
        col.addView(help);
        col.addView(versionLine(), margins(0, pad, 0, 0));

        if (Updater.enabled()) {
            checkUpdates = small(R.string.update_check, v -> checkUpdatesNow());
            col.addView(checkUpdates, smallParams());
        }
        col.addView(small(R.string.licenses, v -> showLicenses()), smallParams());

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        // Pulling the screen down at the top refreshes, the same as the "Refresh now" button.
        pull = new SwipeRefreshLayout(this);
        pull.setColorSchemeColors(Palette.pick(this, Palette.CLEAR.accent));
        pull.setProgressBackgroundColorSchemeColor(Palette.pick(this, Palette.CLEAR.ground));
        pull.setOnRefreshListener(this::refresh);
        pull.addView(sv);
        setContentView(pull);

        Updater.cleanup(this);
        // A new user chooses a community first. Going back without choosing leaves the empty list with its "add"
        // button, and the next start asks again.
        if (b == null && Places.toChoose(this)) pickPlace();
        // Alert notifications need this on Android 13+: ask once, on first start or when the first place is chosen.
        if (Notifier.anyOn(this)) askNotifications();
    }

    private void pickPlace() {
        startActivityForResult(new Intent(this, RegionPickerActivity.class), Places.toChoose(this) ? FIRST_PLACE : ONE_MORE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FIRST_PLACE && resultCode == RESULT_OK) askNotifications();
    }

    @Override
    protected void onResume() {
        super.onResume();
        PowerManager pm = getSystemService(PowerManager.class);
        boolean free = pm.isIgnoringBatteryOptimizations(getPackageName());
        battery.setEnabled(!free);
        battery.setText(free ? R.string.battery_ok : R.string.battery_ask);
        Notifier.sync(this);
        refresh();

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

    /** Android 13 and newer add a tile when the user agrees; on older ones it is dragged in from the shade's own list. */
    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) return;
        getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this, AlertTile.class), getString(R.string.tile_name),
                Icon.createWithResource(this, R.drawable.ic_tile_unknown), getMainExecutor(), result -> {
                    if (result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                            && result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) return;
                    AlertTile.setAdded(this, true);  // Android tells the tile itself a moment later
                    showPlaces();
                });
    }

    /** Adds the tile while there is none, then says which place it shows, when there is a choice. */
    private void showTileButton(List<Region> places) {
        boolean added = AlertTile.added(this);
        tile.setVisibility(added ? places.size() > 1 ? View.VISIBLE : View.GONE : Build.VERSION.SDK_INT >= 33 ? View.VISIBLE : View.GONE);
        if (!added) tile.setText(R.string.tile_add);
        else if (places.size() > 1) tile.setText(getString(R.string.tile_place, AlertTile.place(this).shortName(this)));
    }

    private void chooseTilePlace() {
        List<Region> places = Places.all(this);
        if (places.isEmpty()) return;
        String now = AlertTile.place(this).id;
        String[] items = new String[places.size()];
        int at = 0;
        for (int i = 0; i < items.length; i++) {
            items[i] = places.get(i).shortName(this);
            if (places.get(i).id.equals(now)) at = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.tile_place_title)
                .setSingleChoiceItems(items, at, (d, which) -> {
                    d.dismiss();
                    AlertTile.choose(this, places.get(which).id);
                    AlertTile.update(getApplicationContext(), false);
                    showPlaces();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Fetches every place now. A pull or a tap while a refresh runs waits for that one instead of starting another. */
    private void refresh() {
        if (loading) return;
        Context app = getApplicationContext();
        loading = true;
        showPlaces();
        new Thread(() -> {
            Refresher.refresh(app);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                loading = false;
                pull.setRefreshing(false);
                showPlaces();
            });
        }, "refresh").start();
    }

    // ---------- the watched places ----------

    /** One card per watched place, and what is needed to get their notifications. */
    private void showPlaces() {
        list.removeAllViews();
        List<Region> places = Places.all(this);
        List<Region> onWidgets = Places.onWidgets(this);
        Region onTile = AlertTile.added(this) ? AlertTile.place(this) : null;
        long checked = 0;
        for (Region r : places) {
            AlertState s = AlertState.load(this, r.id);
            checked = Math.max(checked, s.checked);
            boolean widget = false;
            for (Region w : onWidgets) widget |= w.id.equals(r.id);
            list.addView(card(r, s, widget, onTile != null && onTile.id.equals(r.id)), margins(0, 0, 0, dp(12)));
        }
        if (places.isEmpty()) {
            TextView t = new TextView(this);
            t.setText(R.string.places_empty);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            t.setPadding(0, 0, 0, dp(12));
            list.addView(t);
        }
        updated.setText(loading ? getString(R.string.refreshing) : checked > 0 ? getString(R.string.updated, AlertText.when(this, checked)) : "");
        updated.setVisibility(places.isEmpty() ? View.GONE : View.VISIBLE);
        showTileButton(places);

        boolean wanted = false;
        for (Region r : places) wanted |= Notifier.mode(this, r.id) != Notifier.OFF;
        notifyBlocked.setVisibility(wanted && !notificationsAllowed() ? View.VISIBLE : View.GONE);
    }

    /** A place in the widget's colors: name, state, details, the 24-hour bar, its notifications. */
    private View card(Region r, AlertState s, boolean onWidget, boolean onTile) {
        long now = System.currentTimeMillis();
        Palette k = Palette.of(s, now);
        boolean old = s.old(now);
        int ink = Palette.pick(this, k.ink), soft = Palette.pick(this, k.soft);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(Palette.pick(this, k.ground));
        card.setBackground(bg);

        LinearLayout top = new LinearLayout(this);
        TextView place = text(r.shortName(this), 15, soft);
        top.addView(place, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        String shown = (onWidget ? getString(R.string.place_on_widget) : "") + (onWidget && onTile ? " · " : "")
                + (onTile ? getString(R.string.place_on_tile) : "");
        if (!shown.isEmpty()) top.addView(text(shown, 13, soft));
        card.addView(top);

        TextView title = text(AlertText.title(this, s), 24, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);
        StringBuilder t = new StringBuilder(AlertText.since(this, s));
        for (String line : new String[]{AlertText.second(this, s), s.on >= 0 && !old ? AlertText.day(this, s, true) : ""})
            if (!line.isEmpty()) t.append(t.length() > 0 ? "\n" : "").append(line);
        TextView lines = text(t.toString(), 15, ink);
        lines.setLineSpacing(0, 1.15f);
        card.addView(lines);

        FrameLayout box = new FrameLayout(this);
        ImageView track = new ImageView(this);
        track.setImageResource(R.drawable.bar_track);
        track.setScaleType(ImageView.ScaleType.FIT_XY);
        track.setColorFilter(Palette.pick(this, k.track));
        box.addView(track, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView bar = new ImageView(this);
        bar.setScaleType(ImageView.ScaleType.FIT_XY);
        bar.setColorFilter(Palette.pick(this, k.accent));
        bar.addOnLayoutChangeListener((v, l, tp, rt, b, ol, ot, or, ob) -> {
            if (rt - l > 0 && rt - l != or - ol)
                bar.setImageBitmap(WidgetRenderer.drawBar(s, rt - l, b - tp, System.currentTimeMillis()));
        });
        box.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (!old) card.addView(box, margins(0, dp(12), 0, 0, dp(12)));  // the time without data would look like time without alerts

        // Notifications for this place, and removing it when no widget shows it.
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        Button mode = modeChip(r, k);
        mode.setOnClickListener(v -> chooseMode(r));
        bottom.addView(mode, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (!onWidget) {
            Button remove = flat(getString(R.string.place_remove), soft);
            remove.setOnClickListener(v -> confirmRemove(r));
            bottom.addView(remove);
        }
        card.addView(bottom, margins(0, dp(14), 0, 0));
        card.setContentDescription(r.shortName(this) + ". " + title.getText() + ". " + t);
        return card;
    }

    /**
     * The place's notification setting as a pill with a bell: filled in the card's accent color while notifications
     * come, outlined when they are off here or blocked in Android.
     */
    private Button modeChip(Region r, Palette k) {
        int m = Notifier.mode(this, r.id);
        boolean blocked = Notifier.blockedInAndroid(this, r.id), on = m != Notifier.OFF && !blocked;
        int fg = Palette.pick(this, on ? k.onAccent : k.ink);
        Button b = new Button(this, null, 0);
        b.setAllCaps(false);
        b.setText(blocked ? R.string.mode_blocked
                : m == Notifier.SOUND ? R.string.mode_label_sound : m == Notifier.SILENT ? R.string.mode_label_silent : R.string.mode_label_off);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(14), dp(8), dp(18), dp(8));
        b.setStateListAnimator(null);

        android.graphics.drawable.Drawable icon = getDrawable(blocked || m == Notifier.OFF ? R.drawable.ic_bell_off
                : m == Notifier.SOUND ? R.drawable.ic_bell_ring : R.drawable.ic_bell).mutate();
        icon.setTint(fg);
        icon.setBounds(0, 0, dp(20), dp(20));
        b.setCompoundDrawablesRelative(icon, null, null, null);
        b.setCompoundDrawablePadding(dp(8));

        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(22));
        if (on) pill.setColor(Palette.pick(this, k.accent));
        else pill.setStroke(dp(2), Palette.pick(this, k.ink));
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(22));
        mask.setColor(0xFFFFFFFF);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf((fg & 0x00FFFFFF) | 0x40000000), pill, mask));
        return b;
    }

    private void chooseMode(Region r) {
        int[] modes = {Notifier.SOUND, Notifier.SILENT, Notifier.OFF};
        String[] items = {getString(R.string.mode_sound), getString(R.string.mode_silent), getString(R.string.mode_off)};
        int now = Notifier.mode(this, r.id), at = 0;
        for (int i = 0; i < modes.length; i++) if (modes[i] == now) at = i;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.mode_title, r.shortName(this)))
                .setSingleChoiceItems(items, at, (d, which) -> {
                    d.dismiss();
                    Notifier.setMode(this, r.id, modes[which]);
                    Notifier.sync(this);
                    if (modes[which] != Notifier.OFF) {
                        askNotifications();
                        Refresher.schedule(getApplicationContext());
                    }
                    showPlaces();
                })
                .setNeutralButton(R.string.mode_android, (d, w) -> openNotificationSettings(r.id))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmRemove(Region r) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.place_remove_ask, r.shortName(this)))
                .setPositiveButton(R.string.place_remove, (d, w) -> {
                    Places.remove(this, r.id);
                    Notifier.sync(this);
                    showPlaces();
                    // Its push topics and saved state go with the next refresh.
                    Context app = getApplicationContext();
                    new Thread(() -> Refresher.refresh(app), "refresh").start();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * "Version 1.6.3 · commit 1a2b3c4". The commit is the one the app was built from, and a release on GitHub
     * names the same one in its notes; tapping it opens the commit on GitHub.
     */
    private TextView versionLine() {
        TextView v = new TextView(this);
        String commit = BuildInfo.shortCommit(BuildConfig.GIT_COMMIT);
        if (commit == null) {
            v.setText(getString(R.string.version, BuildConfig.VERSION_NAME));
            return v;
        }
        String text = getString(R.string.version_commit, BuildConfig.VERSION_NAME, commit);
        android.text.SpannableString s = new android.text.SpannableString(text);
        int at = text.lastIndexOf(commit), end = at + commit.length();
        if (at >= 0) {
            s.setSpan(new android.text.style.TypefaceSpan("monospace"), at, end, 0);
            String url = BuildInfo.commitUrl(BuildConfig.SOURCE_REPO, BuildConfig.GIT_COMMIT);
            if (url != null) {
                s.setSpan(new android.text.style.URLSpan(url), at, end, 0);
                v.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            }
        }
        v.setText(s);
        return v;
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

    // ---------- notifications in Android ----------

    private boolean notificationsAllowed() {
        return getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
    }

    /** Android 13+ asks for notifications once; after that only its settings can allow them. */
    private void askNotifications() {
        if (notificationsAllowed()) return;
        if (Build.VERSION.SDK_INT >= 33 && (!getPreferences(MODE_PRIVATE).getBoolean("asked_notify", false)
                || shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"))) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notify", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    private void onNotifyBlockedClick() {
        if (Build.VERSION.SDK_INT >= 33 && shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS")) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            return;
        }
        Toast.makeText(this, R.string.notify_blocked, Toast.LENGTH_LONG).show();
        openNotificationSettings(null);
    }

    /** The app's page in Android's notification settings: a group per place, or a place's channel blocked there. */
    private void openNotificationSettings(String regionId) {
        try {
            startActivity(Notifier.settings(this, regionId));
        } catch (android.content.ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        showPlaces();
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
        if (r != null) update.setText(getString(R.string.update_button, r.name));
    }

    /** The browser downloads the APK; opening the downloaded file installs it. */
    private void onUpdateClick() {
        Updater.Release r = Updater.known(this);
        if (r == null) return;
        Toast.makeText(this, Updater.open(this, r) ? R.string.update_opened : R.string.update_no_browser, Toast.LENGTH_LONG).show();
    }

    // ---------- small helpers ----------

    private int dp(int v) {
        return Math.round(v * dens);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    /** A text button on a card, lined up with the card's text. */
    private Button flat(String s, int color) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setText(s);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(color);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, dp(10), dp(4), dp(10));
        return b;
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
