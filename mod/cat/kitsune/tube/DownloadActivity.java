/*
 * KitsuTube (GPL-3.0). See SettingsActivity for what it is based on.
 */
package cat.kitsune.tube;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dalvik.system.PathClassLoader;

/** "Download" from the player lands here: pick a quality and a frame rate. */
public final class DownloadActivity extends Activity {

    private static final Pattern LINK = Pattern.compile("https?://\\S+");
    private static ClassLoader extractor;
    private AlertDialog dialog;
    private String link;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Style.themed(base));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String shared = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        Matcher found = shared == null ? null : LINK.matcher(shared);
        if (found == null || !found.find()) {
            finish();
            return;
        }
        String url = found.group();
        link = url;
        LinearLayout wait = column();
        wait.addView(new ProgressBar(this));
        wait.addView(line("Получаю варианты качества…", 15));
        dialog = builder().setView(wait).create();
        dialog.setOnDismissListener(d -> finish());
        dialog.show();

        Context app = getApplicationContext();
        new Thread(() -> {
            try {
                Class<?> entry = load(app).loadClass("cat.kitsune.extract.Extract");
                String json = (String) entry.getMethod("streams", String.class).invoke(null, url);
                runOnUiThread(() -> list(json));
            } catch (Throwable failure) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                Log.e("KitsuTube", "extract", cause);
                runOnUiThread(() -> {
                    Toast.makeText(app, "Не удалось получить видео: " + cause.getMessage(), Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        }).start();
    }

    /** The extractor lives in its own loader, so its libraries never meet YouTube's classes. */
    static synchronized ClassLoader load(Context context) throws Exception {
        if (extractor != null) return extractor;
        File jar = new File(context.getCodeCacheDir(), "kitsutube-extractor.jar");
        if (jar.exists() && !jar.delete()) throw new IllegalStateException("cannot replace " + jar);
        try (InputStream in = context.getAssets().open("kitsutube/extractor.jar");
             OutputStream out = new FileOutputStream(jar)) {
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        if (!jar.setReadOnly()) throw new IllegalStateException("cannot protect " + jar);
        extractor = new PathClassLoader(jar.getPath(), ClassLoader.getSystemClassLoader().getParent());
        return extractor;
    }

    private void list(String json) {
        if (isFinishing()) return;
        try {
            JSONObject all = new JSONObject(json);
            String title = all.getString("title");
            JSONArray audio = all.getJSONArray("audio");
            JSONObject aac = best(audio, "mp4"), opus = best(audio, "webm");

            // one row for each size, frame rate and container; H.264 wins over AV1
            Map<String, JSONObject> rows = new LinkedHashMap<>();
            List<JSONObject> video = new ArrayList<>();
            JSONArray found = all.getJSONArray("video");
            for (int i = 0; i < found.length(); i++) video.add(found.getJSONObject(i));
            Collections.sort(video, (a, b) -> a.optInt("height") != b.optInt("height")
                    ? b.optInt("height") - a.optInt("height")
                    : a.optInt("fps") != b.optInt("fps") ? b.optInt("fps") - a.optInt("fps")
                    : rank(a) - rank(b));
            for (JSONObject v : video) {
                JSONObject sound = v.optBoolean("muxed") ? null : v.getString("container").equals("webm") ? opus : aac;
                if (!v.optBoolean("muxed") && sound == null) continue;
                String key = v.getInt("height") + "/" + v.getInt("fps");
                if (!rows.containsKey(key)) rows.put(key, v);
            }

            LinearLayout column = column();
            column.addView(line(title, 17));
            for (JSONObject v : rows.values()) {
                JSONObject sound = v.optBoolean("muxed") ? null : v.getString("container").equals("webm") ? opus : aac;
                long bytes = v.optLong("size") + (sound == null ? 0 : sound.optLong("size"));
                String label = v.getInt("height") + "p · " + v.getInt("fps") + " FPS · "
                        + v.getString("container").toUpperCase() + " " + v.optString("codec").split("\\.")[0]
                        + (bytes > 0 ? " · " + Math.max(1, bytes >> 20) + " МБ" : "");
                column.addView(row(label, () -> start(title, v.getString("url"),
                        sound == null ? null : sound.getString("url"), v.getString("container"))));
            }
            if (aac != null) {
                column.addView(row("Только звук · M4A · " + aac.optInt("bitrate") + " кбит/с",
                        () -> start(title, null, aac.getString("url"), "m4a")));
            }
            String cover = all.optString("thumbnail"), face = all.optString("avatar");
            if (!cover.isEmpty()) {
                column.addView(row("Обложка (JPG)", () -> file(title + " · обложка", cover, "jpg", "image/jpeg")));
            }
            if (!face.isEmpty()) {
                column.addView(row("Аватар канала (JPG)",
                        () -> file(title + " · канал", face, "jpg", "image/jpeg")));
            }
            JSONArray subtitles = all.optJSONArray("subtitles");
            for (int i = 0; subtitles != null && i < subtitles.length(); i++) {
                JSONObject one = subtitles.getJSONObject(i);
                String language = one.getString("name");
                column.addView(row("Субтитры: " + language + " (VTT)",
                        () -> file(title + " · " + language, one.getString("url"), "vtt", "text/vtt")));
            }
            column.addView(row("Комментарии (TXT)", () -> comments(title)));
            ScrollView scroll = new ScrollView(this);
            scroll.addView(column);
            dialog.setOnDismissListener(null);
            dialog.dismiss();
            dialog = builder().setView(scroll).create();
            dialog.setOnDismissListener(d -> finish());
            dialog.show();
        } catch (Exception broken) {
            Log.e("KitsuTube", "list", broken);
            Toast.makeText(this, "Не удалось разобрать ответ: " + broken.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private static int rank(JSONObject v) {
        String codec = v.optString("codec");
        return (codec.startsWith("avc") ? 0 : codec.startsWith("vp") ? 1 : 2) + (v.optBoolean("muxed") ? 3 : 0);
    }

    private static JSONObject best(JSONArray audio, String container) throws Exception {
        JSONObject best = null;
        for (int i = 0; i < audio.length(); i++) {
            JSONObject a = audio.getJSONObject(i);
            if (!a.getString("container").equals(container)) continue;
            if (best == null || a.optInt("original") > best.optInt("original")
                    || (a.optInt("original") == best.optInt("original")
                    && a.optInt("bitrate") > best.optInt("bitrate"))) {
                best = a;
            }
        }
        return best;
    }

    private interface Choice {
        void run() throws Exception;
    }

    private View row(String label, Choice choice) {
        TextView view = line(label, 16);
        view.setBackground(Style.plate(this, Style.get(this), 22, 22));
        view.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        view.setPadding(px(20), px(16), px(20), px(16));
        view.setOnClickListener(v -> {
            try {
                choice.run();
            } catch (Exception broken) {
                Log.e("KitsuTube", "start", broken);
            }
        });
        return view;
    }

    private void start(String title, String video, String audio, String container) {
        startForegroundService(new Intent(this, DownloadService.class)
                .putExtra("title", title).putExtra("video", video)
                .putExtra("audio", audio).putExtra("container", container));
        Toast.makeText(this, "Скачивание началось", Toast.LENGTH_SHORT).show();
        dialog.dismiss();
    }

    /** A single file fetched as it is. */
    private void file(String title, String url, String extension, String mime) {
        startForegroundService(new Intent(this, DownloadService.class).putExtra("title", title)
                .putExtra("audio", url).putExtra("container", extension).putExtra("mime", mime));
        Toast.makeText(this, "Скачивание началось", Toast.LENGTH_SHORT).show();
        dialog.dismiss();
    }

    /** The service does it: a thread of ours is frozen once the app is left. */
    private void comments(String title) {
        startForegroundService(new Intent(this, DownloadService.class)
                .putExtra("title", title).putExtra("comments", link));
        Toast.makeText(this, "Собираю комментарии…", Toast.LENGTH_SHORT).show();
        dialog.dismiss();
    }

    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(this, Style.night(this)
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(16), px(20), px(16), px(16));
        column.setBackground(new ColorDrawable(Style.page(this, Style.get(this))));
        return column;
    }

    private TextView line(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Style.ink(this));
        view.setTypeface(Style.font(this, false));
        view.setPadding(px(8), px(8), px(8), px(8));
        return view;
    }

    private int px(float dp) {
        return Math.round(Style.dp(this, dp));
    }
}
