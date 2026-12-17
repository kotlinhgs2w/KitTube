/*
 * KitsuTube (GPL-3.0). The region YouTube is told to use, and the way to it.
 *
 * The region is YouTube's own "Location" setting, written for it at start-up.
 * It changes what YouTube offers, not where the phone's traffic goes, so it does
 * not open a blocked YouTube by itself. For that there is the route:
 *
 *  - bypass: a small proxy inside the app that sends the first TLS message in
 *    two pieces, so a filter that looks for the site name does not find it;
 *  - own proxy: an HTTP proxy the user has.
 *
 * Both are handed to the app through the Java proxy properties, which Cronet
 * (YouTube's network stack) and HttpURLConnection read when they start.
 */
package cat.kitsune.tube;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

final class Net {

    static final String[] REGIONS = {"Казахстан", "США", "Германия", "Нидерланды", "Турция", "Польша",
            "Великобритания", "Япония", "Россия", "Украина", "Узбекистан", "Киргизия", "Не менять"};
    private static final String[] CODES = {"KZ", "US", "DE", "NL", "TR", "PL", "GB", "JP", "RU", "UA", "UZ", "KG", null};

    static final String[] ROUTES = {"Напрямую", "Обход блокировки", "Свой прокси"};
    static final String[] ROUTE_NOTES = {"Как обычный YouTube",
            "Без серверов: первый пакет делится, и фильтр не видит адрес сайта",
            "HTTP-прокси без пароля, адрес и порт"};

    /** Connections that went through the built-in proxy since the app started. */
    static final AtomicInteger served = new AtomicInteger();

    private static ServerSocket server;
    private static ExecutorService pool;

    private Net() {
    }

    static int region(Context c) {
        return Style.pick(c, "region", REGIONS, 0);
    }

    static int route(Context c) {
        return Style.pick(c, "route", ROUTES, 0);
    }

    static String proxy(Context c) {
        return Style.prefs(c).getString("proxy", "");
    }

    /** "host:port", or null when it is not one. */
    static String[] address(String text) {
        String clean = text.trim().replaceFirst("^https?://", "").replaceFirst("/+$", "");
        int colon = clean.lastIndexOf(':');
        if (colon < 1 || clean.indexOf('@') >= 0 || clean.indexOf(' ') >= 0) return null;
        try {
            int port = Integer.parseInt(clean.substring(colon + 1));
            if (port < 1 || port > 65535) return null;
        } catch (NumberFormatException no) {
            return null;
        }
        return new String[]{clean.substring(0, colon), clean.substring(colon + 1)};
    }

    /** At start-up, before YouTube opens a connection. */
    static void start(Context c) {
        region(c, region(c));
        int route = route(c);
        try {
            if (route == 1) {
                use("127.0.0.1", String.valueOf(listen()));
            } else if (route == 2) {
                String[] own = address(proxy(c));
                if (own != null) use(own[0], own[1]);
            }
        } catch (IOException broken) {
            Log.w("KitsuTube", "bypass did not start", broken);
        }
    }

    /** Write YouTube's own "Location" setting. */
    static void region(Context c, int which) {
        SharedPreferences youtube = c.getSharedPreferences("youtube", Context.MODE_PRIVATE);
        String code = CODES[which];
        if (code != null) {
            youtube.edit().putString("country", code).putBoolean("kitsutube_country", true).apply();
        } else if (youtube.getBoolean("kitsutube_country", false)) {
            youtube.edit().remove("country").remove("kitsutube_country").apply();
        }
    }

    private static void use(String host, String port) {
        for (String kind : new String[]{"http", "https"}) {
            System.setProperty(kind + ".proxyHost", host);
            System.setProperty(kind + ".proxyPort", port);
        }
    }

    // ------------------------------------------------------- the built-in proxy

    private static synchronized int listen() throws IOException {
        if (server == null) {
            ServerSocket opened = new ServerSocket(0, 64, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
            server = opened;
            pool = Executors.newCachedThreadPool(work -> {
                Thread thread = new Thread(work, "kitsutube-route");
                thread.setDaemon(true);
                return thread;
            });
            pool.execute(() -> {
                while (!opened.isClosed()) {
                    try {
                        Socket client = opened.accept();
                        pool.execute(() -> serve(client));
                    } catch (IOException closed) {
                        return;
                    }
                }
            });
        }
        return server.getLocalPort();
    }

    private static void serve(Socket client) {
        try (Socket near = client; Socket far = new Socket()) {
            near.setTcpNoDelay(true);
            InputStream from = near.getInputStream();
            String head = head(from);
            String[] first = head.substring(0, head.indexOf('\r')).split(" ");
            if (first.length != 3) return;
            boolean tunnel = first[0].equals("CONNECT");
            String host;
            int port;
            if (tunnel) {
                int colon = first[1].lastIndexOf(':');
                host = first[1].substring(0, colon).replace("[", "").replace("]", "");
                port = Integer.parseInt(first[1].substring(colon + 1));
            } else {
                URI to = URI.create(first[1]);
                host = to.getHost();
                port = to.getPort() < 0 ? 80 : to.getPort();
            }
            far.connect(new InetSocketAddress(host, port), 15000);
            far.setTcpNoDelay(true);
            OutputStream out = far.getOutputStream();
            served.incrementAndGet();
            if (tunnel) {
                near.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                if (port == 443) hello(from, out);
            } else {
                URI to = URI.create(first[1]);
                String path = (to.getRawPath() == null || to.getRawPath().isEmpty() ? "/" : to.getRawPath())
                        + (to.getRawQuery() == null ? "" : "?" + to.getRawQuery());
                out.write((first[0] + " " + path + " " + first[2] + head.substring(head.indexOf('\r')))
                        .getBytes(StandardCharsets.ISO_8859_1));
            }
            pool.execute(() -> pipe(far, near));
            pipe(near, far);
        } catch (Exception gone) {
            // a connection that did not work out: the app retries on its own
        }
    }

    /** The request up to and with the empty line. */
    private static String head(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int end = 0;
        while (end != 0x0d0a0d0a) {
            int next = in.read();
            if (next < 0 || head.size() > 16384) throw new IOException("no request");
            head.write(next);
            end = end << 8 | next;
        }
        return new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    /** The first TLS record, sent on as two records in two packets, cut inside the site name. */
    private static void hello(InputStream from, OutputStream to) throws IOException, InterruptedException {
        DataInputStream in = new DataInputStream(from);
        byte[] header = new byte[5];
        in.readFully(header);
        int length = (header[3] & 0xff) << 8 | header[4] & 0xff;
        if (header[0] != 0x16 || length < 2 || length > 16640) {
            to.write(header);
            return;
        }
        byte[] body = new byte[length];
        in.readFully(body);
        int cut = cut(body);
        to.write(record(header, body, 0, cut));
        to.flush();
        Thread.sleep(10);
        to.write(record(header, body, cut, length));
        to.flush();
    }

    private static byte[] record(byte[] header, byte[] body, int from, int to) {
        byte[] out = new byte[5 + to - from];
        System.arraycopy(header, 0, out, 0, 3);
        out[3] = (byte) ((to - from) >> 8);
        out[4] = (byte) (to - from);
        System.arraycopy(body, from, out, 5, to - from);
        return out;
    }

    /** The middle of the server name in a ClientHello, or 1 when it has none. */
    static int cut(byte[] b) {
        try {
            int at = 38;                                   // type, length, version, random
            at += 1 + (b[at] & 0xff);                      // session id
            at += 2 + ((b[at] & 0xff) << 8 | b[at + 1] & 0xff);   // cipher suites
            at += 1 + (b[at] & 0xff);                      // compression
            at += 2;                                       // length of the extensions
            while (at + 4 <= b.length) {
                int type = (b[at] & 0xff) << 8 | b[at + 1] & 0xff;
                int size = (b[at + 2] & 0xff) << 8 | b[at + 3] & 0xff;
                if (type == 0) {
                    int name = (b[at + 7] & 0xff) << 8 | b[at + 8] & 0xff;
                    int middle = at + 9 + name / 2;
                    return middle > 0 && middle < b.length ? middle : 1;
                }
                at += 4 + size;
            }
        } catch (ArrayIndexOutOfBoundsException unusual) {
            // cut at the start instead
        }
        return 1;
    }

    private static void pipe(Socket from, Socket to) {
        try {
            byte[] buffer = new byte[16384];
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            to.shutdownOutput();
        } catch (IOException closed) {
            try {
                to.close();
                from.close();
            } catch (IOException ignored) {
                // both are going away
            }
        }
    }
}
