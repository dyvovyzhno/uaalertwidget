package se.muntian.uaalertwidget;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/**
 * Receives the server's push and refreshes at once: the widgets update and, if a place changed, a notification goes
 * out. A push made from a Ukraine Alarm webhook also says what changed: an alert's start is told from it before any
 * request, and {@link Overlay} shows it until siren.pp.ua catches up.
 */
public class AlertMessagingService extends FirebaseMessagingService {
    /** Android gives a high-priority push about 20 s; leave room. */
    private static final long BUDGET_MS = 17_000L;

    @Override
    public void onMessageReceived(RemoteMessage message) {
        Refresher.push(getApplicationContext(), message.getData());
        Refresher.refresh(getApplicationContext(), BUDGET_MS);
    }

    @Override
    public void onNewToken(String token) {
        Push.forgetTopics(getApplicationContext());
        new Thread(() -> Refresher.refresh(getApplicationContext()), "refresh").start();
    }
}
