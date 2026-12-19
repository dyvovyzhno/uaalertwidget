package se.muntian.uaalertwidget;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/** Receives the server's push and refreshes at once: the widgets update and, if a place changed, a notification goes out. */
public class AlertMessagingService extends FirebaseMessagingService {
    /** Android gives a high-priority push about 20 s; leave room. */
    private static final long BUDGET_MS = 17_000L;

    @Override
    public void onMessageReceived(RemoteMessage message) {
        Refresher.refresh(getApplicationContext(), BUDGET_MS);
    }

    @Override
    public void onNewToken(String token) {
        Push.forgetTopics(getApplicationContext());
        new Thread(() -> Refresher.refresh(getApplicationContext()), "refresh").start();
    }
}
