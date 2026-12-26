package se.muntian.uaalertwidget;

import android.content.ContextWrapper;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A context with only saved settings, kept in memory: enough to try what the app reads and writes there. */
final class FakeContext extends ContextWrapper {
    private final Map<String, Saved> files = new HashMap<>();

    FakeContext() {
        super(null);
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return files.computeIfAbsent(name, n -> new Saved());
    }

    private static final class Saved implements SharedPreferences {
        private final Map<String, Object> m = new HashMap<>();

        @SuppressWarnings("unchecked")
        private <T> T get(String k, T def) {
            return m.containsKey(k) ? (T) m.get(k) : def;
        }

        public Map<String, ?> getAll() { return new HashMap<>(m); }
        public String getString(String k, String d) { return get(k, d); }
        public Set<String> getStringSet(String k, Set<String> d) { return get(k, d); }
        public int getInt(String k, int d) { return get(k, d); }
        public long getLong(String k, long d) { return get(k, d); }
        public float getFloat(String k, float d) { return get(k, d); }
        public boolean getBoolean(String k, boolean d) { return get(k, d); }
        public boolean contains(String k) { return m.containsKey(k); }
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }

        public Editor edit() {
            Map<String, Object> put = new HashMap<>();
            Set<String> gone = new HashSet<>();
            return new Editor() {
                private Editor set(String k, Object v) { gone.remove(k); put.put(k, v); return this; }
                public Editor putString(String k, String v) { return set(k, v); }
                public Editor putStringSet(String k, Set<String> v) { return set(k, new HashSet<>(v)); }
                public Editor putInt(String k, int v) { return set(k, v); }
                public Editor putLong(String k, long v) { return set(k, v); }
                public Editor putFloat(String k, float v) { return set(k, v); }
                public Editor putBoolean(String k, boolean v) { return set(k, v); }
                public Editor remove(String k) { put.remove(k); gone.add(k); return this; }
                public Editor clear() { gone.addAll(m.keySet()); return this; }
                public boolean commit() { apply(); return true; }
                public void apply() { m.keySet().removeAll(gone); m.putAll(put); }
            };
        }
    }
}
