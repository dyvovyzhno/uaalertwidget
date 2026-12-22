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

    /** An answer's text with the two headers that tell how old it is. */
    static final class Answer {
        final String body;
        /** The server's clock when it sent this ("Date"), 0 when missing. */
        final long date;
        /** siren.pp.ua's "X-Snapshot-Age", null when missing. */
        final String snapshotAge;

        Answer(String body, long date, String snapshotAge) {
            this.body = body;
            this.date = date;
            this.snapshotAge = snapshotAge;
        }
    }

    private Http() { }

    static String get(String url) throws IOException {
        return get(url, WORST_MS).body;
    }

    /** The same within a shorter time: both timeouts shrink in proportion when maxMs is below {@link #WORST_MS}. */
    static Answer get(String url, long maxMs) throws IOException {
        double share = Math.min(1.0, maxMs / (double) WORST_MS);
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout((int) (CONNECT_MS * share));
        con.setReadTimeout((int) (READ_MS * share));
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
                return new Answer(out.toString("UTF-8"), con.getDate(), con.getHeaderField("X-Snapshot-Age"));
            }
        } finally {
            con.disconnect();
        }
    }
}
