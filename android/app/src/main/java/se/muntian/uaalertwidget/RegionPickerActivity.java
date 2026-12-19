package se.muntian.uaalertwidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.text.Collator;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Picks a place: oblast, then district, then community, or a search over all of them.
 * Opens when a widget is added (and from its settings), or from the app for every widget.
 */
public class RegionPickerActivity extends Activity {
    /** Pass true to change the place of every widget, not one. */
    static final String EXTRA_ALL = "all";
    private static final long CACHE_FOR = 7 * 86_400_000L;

    private static final class Node {
        final String id, name, type, folded;
        final Node parent;
        final List<Node> kids = new ArrayList<>();
        Node(String id, String name, String type, Node parent) { this.id = id; this.name = name; this.type = type; this.parent = parent; folded = fold(name); }

        Region region() {
            StringBuilder chain = new StringBuilder(id), parents = new StringBuilder();
            for (Node p = parent; p != null && p.id != null; p = p.parent) {
                chain.append(',').append(p.id);
                if (parents.length() > 0) parents.append(", ");
                parents.append(p.name);
            }
            return new Region(id, name, chain.toString(), parents.toString());
        }
    }

    /** One row: a place to pick, or a folder to open. */
    private static final class Row {
        final String title, sub;
        final Node node;
        final boolean open;
        Row(String title, String sub, Node node, boolean open) { this.title = title; this.sub = sub; this.node = node; this.open = open; }
    }

    private static final Collator UK = Collator.getInstance(new Locale("uk", "UA"));

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private boolean all;
    private Node root, at;
    private final List<Node> flat = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private TextView head;
    private EditText search;
    private Adapter adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setResult(RESULT_CANCELED);
        Intent in = getIntent();
        widgetId = in.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        all = in.getBooleanExtra(EXTRA_ALL, false);

        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * d);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad * 2, pad, 0);

        head = new TextView(this);
        head.setTextSize(22);
        head.setTypeface(head.getTypeface(), android.graphics.Typeface.BOLD);
        head.setText(R.string.pick_title);
        col.addView(head);

        search = new EditText(this);
        search.setHint(R.string.pick_search_hint);
        search.setSingleLine(true);
        col.addView(search);

        ListView list = new ListView(this);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> click(rows.get(pos)));
        col.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(col);

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int e) { }
            public void onTextChanged(CharSequence s, int a, int c, int e) { }
            public void afterTextChanged(Editable e) { show(); }
        });

        rows.add(new Row(getString(R.string.pick_loading), "", null, false));
        adapter.notifyDataSetChanged();
        new Thread(this::loadTree).start();
    }

    /** The list barely changes: a copy younger than a week opens at once, else it is fetched, else any copy. */
    private void loadTree() {
        File cache = new File(getFilesDir(), "regions.json");
        String json = null;
        boolean fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < CACHE_FOR;
        if (fresh) json = read(cache);
        if (json == null) {
            try {
                json = SirenApi.regions();
                try (FileOutputStream out = new FileOutputStream(cache)) { out.write(json.getBytes(StandardCharsets.UTF_8)); }
            } catch (Exception e) {
                if (cache.exists()) json = read(cache);
            }
        }
        Node r = new Node(null, "Україна", "Root", null);
        try {
            JSONArray states = new JSONObject(json).getJSONArray("states");
            for (int i = 0; i < states.length(); i++) add(r, states.getJSONObject(i));
        } catch (Exception e) {
            r = null;
        }
        final Node done = r;
        runOnUiThread(() -> {
            if (done == null) {
                rows.clear();
                rows.add(new Row(getString(R.string.pick_offline), getString(R.string.pick_offline_sub), null, false));
                adapter.notifyDataSetChanged();
                return;
            }
            root = done;
            at = root;
            show();
        });
    }

    private static String read(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** Lower case, one kind of apostrophe: "Кам’янське" is found by "кам'янське". */
    static String fold(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[’ʼ‘`´]", "'");
    }

    private void add(Node parent, JSONObject o) {
        Node n = new Node(o.optString("regionId"), o.optString("regionName"), o.optString("regionType"), parent);
        parent.kids.add(n);
        flat.add(n);
        JSONArray kids = o.optJSONArray("regionChildIds");
        if (kids != null) for (int i = 0; i < kids.length(); i++) add(n, kids.optJSONObject(i));
        Collections.sort(n.kids, (a, b) -> UK.compare(a.name, b.name));
        if (parent.parent == null) Collections.sort(parent.kids, (a, b) -> {
            // Kharkiv city first, then the oblasts by name.
            if (a.id.equals("1293") != b.id.equals("1293")) return a.id.equals("1293") ? -1 : 1;
            return UK.compare(a.name, b.name);
        });
    }

    private void show() {
        if (root == null) return;
        rows.clear();
        String q = fold(search.getText().toString().trim());
        if (!q.isEmpty()) {
            head.setText(R.string.pick_search);
            for (Node n : flat) {
                if (!n.folded.contains(q)) continue;
                Region r = n.region();
                rows.add(new Row(n.name, r.parents.isEmpty() ? kind(n) : r.parents, n, false));
                if (rows.size() >= 200) break;
            }
            if (rows.isEmpty()) rows.add(new Row(getString(R.string.pick_nothing), "", null, false));
        } else {
            head.setText(at == root ? getString(R.string.pick_title) : at.name);
            boolean oblast = at.type.equals("State");
            if (at != root) rows.add(new Row(getString(oblast ? R.string.pick_whole_oblast : R.string.pick_whole_district),
                    getString(oblast ? R.string.pick_whole_oblast_sub : R.string.pick_whole_district_sub), at, false));
            for (Node n : at.kids) {
                boolean open = !n.kids.isEmpty();
                String sub = open ? getResources().getQuantityString(n.type.equals("State") ? R.plurals.pick_oblast_n : R.plurals.pick_district_n, n.kids.size(), n.kids.size())
                        : n.id.equals("1293") ? getString(R.string.pick_city) : "";
                rows.add(new Row(n.name, sub, n, open));
            }
        }
        adapter.notifyDataSetChanged();
    }

    private String kind(Node n) {
        return getString(n.type.equals("State") ? R.string.type_oblast : n.type.equals("District") ? R.string.type_district : R.string.type_community);
    }

    private void click(Row r) {
        if (r.node == null) return;
        if (r.open) {
            at = r.node;
            show();
            return;
        }
        pick(r.node.region());
    }

    private void pick(Region r) {
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            Region.setForWidget(this, widgetId, r);
        } else {
            Region.setDefault(this, r);
            if (all) for (int id : WidgetRenderer.ids(this)) Region.setForWidget(this, id, r);
        }
        final android.content.Context app = getApplicationContext();
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID)
            WidgetRenderer.render(app, AppWidgetManager.getInstance(app), widgetId, true);
        else if (all)
            WidgetRenderer.renderAll(app, true);
        new Thread(() -> Refresher.refresh(app), "refresh").start();  // also caches the English name
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")  // the new back callbacks start at Android 13; this works on all versions
    public void onBackPressed() {
        if (search.getText().length() > 0) { search.setText(""); return; }
        if (at != null && at != root) { at = at.parent; show(); return; }
        super.onBackPressed();
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View cv, ViewGroup parent) {
            if (cv == null) cv = getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
            Row r = rows.get(i);
            ((TextView) cv.findViewById(android.R.id.text1)).setText(r.open ? r.title + "  ›" : r.title);
            TextView sub = cv.findViewById(android.R.id.text2);
            sub.setText(r.sub);
            sub.setVisibility(r.sub.isEmpty() ? View.GONE : View.VISIBLE);
            return cv;
        }
    }
}
