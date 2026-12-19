package se.muntian.uaalertwidget;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** The one place the app talks HTTP: short timeouts, a clear User-Agent, UTF-8 text back. */
final class Http {
    static final int CONNECT_MS = 6_000, READ_MS = 8_000;
    /** The longest one request can take; callers budget their time with it. */
    static final long WORST_MS = CONNECT_MS + READ_MS;

    private Http() { }

    static String get(String url) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(CONNECT_MS);
        con.setReadTimeout(READ_MS);
        con.setRequestProperty("Accept", "application/json");
        con.setRequestProperty("User-Agent", "UAAlertsWidget/" + BuildConfig.VERSION_NAME + " (Android)");
        try {
            int code = con.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code + " for " + url);
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            con.disconnect();
        }
    }
}
