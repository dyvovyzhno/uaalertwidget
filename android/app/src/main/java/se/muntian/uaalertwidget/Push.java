package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.HashSet;
import java.util.Set;

/**
 * Push from Firebase Cloud Messaging. The server (functions/ in the repo) sends a message to topic "r&lt;regionId&gt;"
 * when an alert there starts, changes or ends; the app subscribes to the topics of its places, their districts and
 * oblasts. A push says "look now": the app then refreshes and decides itself what changed for each place. A push the
 * server makes from a Ukraine Alarm webhook also carries the new state, which {@link Overlay} lays over the list.
 */
final class Push {
    private Push() { }

    /** False when the build has no Firebase config (google-services.json); then only the 5-minute checks run. */
    static boolean available(Context c) {
        return !FirebaseApp.getApps(c).isEmpty();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("push", Context.MODE_PRIVATE);
    }

    static String topic(String regionId) {
        return "r" + regionId;
    }

    /** Subscribes to the topics of these region ids and leaves the rest. Cheap when nothing changed. */
    static void sync(Context c, Set<String> regionIds) {
        if (!available(c)) return;
        Set<String> have = new HashSet<>(prefs(c).getStringSet("topics", new HashSet<>()));
        FirebaseMessaging fm = FirebaseMessaging.getInstance();
        for (String id : regionIds) {
            if (have.contains(id)) continue;
            fm.subscribeToTopic(topic(id)).addOnSuccessListener(v -> mark(c, id, true));
        }
        for (String id : have) {
            if (regionIds.contains(id)) continue;
            fm.unsubscribeFromTopic(topic(id)).addOnSuccessListener(v -> mark(c, id, false));
        }
    }

    private static synchronized void mark(Context c, String id, boolean on) {
        Set<String> s = new HashSet<>(prefs(c).getStringSet("topics", new HashSet<>()));
        if (on) s.add(id); else s.remove(id);
        prefs(c).edit().putStringSet("topics", s).apply();
    }

    /** A new FCM token loses the subscriptions: forget them, the next refresh subscribes again. */
    static void forgetTopics(Context c) {
        prefs(c).edit().remove("topics").apply();
    }
}
