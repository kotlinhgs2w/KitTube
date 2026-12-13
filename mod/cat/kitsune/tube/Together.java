/*
 * KitsuTube (GPL-3.0). Watching one video on up to four phones: the host's
 * player is told to the server, the others follow it.
 */
package cat.kitsune.tube;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

final class Together {

    /** Further apart than this, a guest is moved to where the host is. */
    private static final long SLACK = 2500;

    private static final ScheduledExecutorService work = Executors.newSingleThreadScheduledExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static ScheduledFuture<?> loop;
    private static Context app;

    static volatile String code, status;
    private static String key, member, opened;
    private static int failures;

    static boolean hosting() {
        return code != null && key != null;
    }

    static void host(Context context, Runnable then) {
        app = context.getApplicationContext();
        work.execute(() -> {
            try {
                JSONObject room = Cloud.call("POST", "/room", null, null);
                stopNow();
                code = room.getString("code");
                key = room.getString("key");
                status = "Ждём гостей";
                start();
            } catch (Exception failed) {
                say("Комнату создать не получилось");
            }
            main.post(then);
        });
    }

    static void join(Context context, String typed, Runnable then) {
        app = context.getApplicationContext();
        String room = typed.trim().toUpperCase(java.util.Locale.ROOT);
        work.execute(() -> {
            try {
                if (!room.matches("[A-Z2-9]{6}")) throw new Cloud.Refused(404);
                String name = Cloud.member();
                Cloud.call("GET", "/room/" + room + "?member=" + name, null, null);
                stopNow();
                code = room;
                member = name;
                status = "Подключено";
                start();
                say("Подключено: откройте плеер и смотрите вместе");
            } catch (Cloud.Refused no) {
                say(no.status == 404 ? "Такой комнаты нет" : no.status == 403 ? "В комнате уже четверо" : no.getMessage());
            } catch (Exception failed) {
                say("Подключиться не получилось");
            }
            main.post(then);
        });
    }

    static void leave(Runnable then) {
        work.execute(() -> {
            if (hosting()) {
                try {
                    Cloud.call("DELETE", "/room/" + code, null, key);
                } catch (Exception gone) {
                    Log.w("KitsuTube", "leave", gone);
                }
            }
            stopNow();
            main.post(then);
        });
    }

    private static void start() {
        failures = 0;
        loop = work.scheduleWithFixedDelay(Together::turn, 0, 2, TimeUnit.SECONDS);
    }

    private static void stopNow() {
        if (loop != null) loop.cancel(false);
        loop = null;
        code = key = member = opened = status = null;
    }

    private static void turn() {
        try {
            if (hosting()) tell();
            else if (code != null) follow();
            failures = 0;
        } catch (Cloud.Refused no) {
            if (no.status == 404) {
                say("Комната закрыта");
                stopNow();
            }
        } catch (Exception offline) {
            Log.w("KitsuTube", "together", offline);
            if (++failures == 5) say("Нет связи с комнатой");
        }
    }

    private static void tell() throws Exception {
        String video = Watch.currentId();
        JSONObject now = new JSONObject().put("video", video == null ? "" : video)
                .put("position", Math.max(0, Watch.position())).put("playing", Watch.playing());
        int guests = Cloud.call("PUT", "/room/" + code, now, key).getInt("guests");
        status = "Гостей: " + guests;
    }

    private static void follow() throws Exception {
        long asked = android.os.SystemClock.elapsedRealtime();
        JSONObject host = Cloud.call("GET", "/room/" + code + "?member=" + member, null, null);
        long travel = (android.os.SystemClock.elapsedRealtime() - asked) / 2;
        String video = host.getString("video");
        if (video.isEmpty()) {
            status = "Ведущий пока ничего не включил";
            return;
        }
        boolean playing = host.getBoolean("playing");
        long there = host.getLong("position") + (playing ? host.getLong("age") + travel : 0);
        status = "Смотрим вместе";
        main.post(() -> {
            if (code == null) return;
            if (!video.equals(Watch.currentId())) {
                // opened once: the player needs a few turns to get going
                if (!video.equals(opened)) {
                    opened = video;
                    app.startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://www.youtube.com/watch?v=" + video))
                            .setPackage(app.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return;
            }
            Watch.follow(playing, there, SLACK);
        });
    }

    private static void say(String words) {
        main.post(() -> Toast.makeText(app, words, Toast.LENGTH_LONG).show());
    }
}
