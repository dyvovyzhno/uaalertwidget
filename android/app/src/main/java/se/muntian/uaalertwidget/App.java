package se.muntian.uaalertwidget;

import android.app.Application;

/** Starts before the screens, the widget and the pushes: tells a new user from an update before anything is saved. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Places.setUp(this);
    }
}
