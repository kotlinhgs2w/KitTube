/*
 * KitsuTube (GPL-3.0). Talking to KitsuTube's own server (server/worker.js).
 */
package cat.kitsune.tube;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

final class Cloud {

    private static final String SERVER = "https://kitsutube.sonic-nurali.workers.dev";

    /** The server said no; the status says why. */
    static final class Refused extends IOException {
        final int status;

        Refused(int status) {
            super("сервер ответил " + status);
            this.status = status;
        }
    }

    /** Call off the main thread. */
    static JSONObject call(String method, String path, JSONObject body, String key) throws Exception {
        return call(method, path, body, key, "x-key");
    }

    /** The same, with the key sent in the header of the given name. */
    static JSONObject call(String method, String path, JSONObject body, String key, String header)
            throws Exception {
        HttpURLConnection link = (HttpURLConnection) new URL(SERVER + path).openConnection();
        link.setConnectTimeout(10000);
        link.setReadTimeout(10000);
        link.setRequestMethod(method);
        link.setRequestProperty("User-Agent", "KitsuTube");
        if (key != null) link.setRequestProperty(header, key);
        try {
            if (body != null) {
                link.setDoOutput(true);
                link.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = link.getOutputStream()) {
                    out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = link.getResponseCode();
            if (status != 200) throw new Refused(status);
            ByteArrayOutputStream read = new ByteArrayOutputStream();
            try (InputStream in = link.getInputStream()) {
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) > 0; ) read.write(buffer, 0, n);
            }
            return new JSONObject(read.toString("UTF-8"));
        } finally {
            link.disconnect();
        }
    }

    /** A name for this phone in one room, made anew each time. */
    static String member() {
        String letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 8; i++) name.append(letters.charAt(random.nextInt(letters.length())));
        return name.toString();
    }
}
