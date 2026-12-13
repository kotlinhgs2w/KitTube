/*
 * KitsuTube (GPL-3.0). See SettingsActivity for what it is based on.
 */
package cat.kitsune.tube;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Fetches the chosen streams, joins picture and sound, and puts the file in Downloads. */
public final class DownloadService extends Service {

    private static final String CHANNEL = "kitsutube_downloads";
    private static final long CHUNK = 8L << 20;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final AtomicInteger pending = new AtomicInteger();
    private NotificationManager notices;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        notices = getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL, "Загрузки KitsuTube",
                NotificationManager.IMPORTANCE_LOW));
        startForeground(1001, notice("Загрузка", "В очереди", -1));
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        pending.incrementAndGet();
        String title = intent.getStringExtra("title"), video = intent.getStringExtra("video");
        String audio = intent.getStringExtra("audio"), container = intent.getStringExtra("container");
        work.execute(() -> {
            String name = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
            if (name.length() > 80) name = name.substring(0, 80);
            if (name.isEmpty()) name = "video";
            File picture = new File(getCacheDir(), "kt-video"), sound = new File(getCacheDir(), "kt-audio");
            File joined = new File(getCacheDir(), "kt-joined");
            int done = 2000 + (int) (System.currentTimeMillis() % 100000);
            try {
                if (video != null) fetch(video, picture, name + " · видео");
                if (audio != null) fetch(audio, sound, name + " · звук");
                File result = video != null ? picture : sound;
                if (video != null && audio != null) {
                    notices.notify(1001, notice(name, "Склеиваю видео и звук", -1));
                    join(picture, sound, joined, container.equals("webm"));
                    result = joined;
                }
                publish(result, name + "." + container, mime(container, video == null));
                notices.notify(done, notice(name, "Сохранено в Загрузки/KitsuTube", -2));
            } catch (Exception broken) {
                Log.e("KitsuTube", "download", broken);
                notices.notify(done, notice(name, "Не скачалось: " + broken.getMessage(), -2));
            } finally {
                picture.delete();
                sound.delete();
                joined.delete();
                if (pending.decrementAndGet() == 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                }
            }
        });
        return START_NOT_STICKY;
    }

    private Notification notice(String title, String text, int progress) {
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(progress == -2 ? android.R.drawable.stat_sys_download_done
                        : android.R.drawable.stat_sys_download)
                .setContentTitle(title).setContentText(text).setOnlyAlertOnce(true);
        if (progress >= -1 && progress != -2) builder.setProgress(100, Math.max(0, progress), progress < 0);
        return builder.build();
    }

    /** In ranges: one long request is slowed to a crawl by the video servers. */
    private void fetch(String url, File into, String label) throws Exception {
        long at = 0, total = -1;
        int shown = -1;
        byte[] buffer = new byte[1 << 16];
        try (OutputStream out = new FileOutputStream(into)) {
            while (total < 0 || at < total) {
                HttpURLConnection link = (HttpURLConnection) new URL(url).openConnection();
                link.setConnectTimeout(20000);
                link.setReadTimeout(30000);
                link.setRequestProperty("Range", "bytes=" + at + "-" + (at + CHUNK - 1));
                int code = link.getResponseCode();
                if (code != 206 && code != 200) throw new IllegalStateException("сервер ответил " + code);
                if (total < 0) {
                    String range = link.getHeaderField("Content-Range");
                    total = range != null ? Long.parseLong(range.substring(range.lastIndexOf('/') + 1))
                            : link.getContentLengthLong();
                }
                long before = at;
                try (InputStream in = link.getInputStream()) {
                    for (int n; (n = in.read(buffer)) > 0; ) {
                        out.write(buffer, 0, n);
                        at += n;
                        int percent = total > 0 ? (int) (at * 100 / total) : -1;
                        if (percent >= shown + 3) {
                            shown = percent;
                            notices.notify(1001, notice(label, percent + "%", percent));
                        }
                    }
                } finally {
                    link.disconnect();
                }
                if (at == before) throw new IllegalStateException("соединение оборвалось");
                if (code == 200) break;
            }
        }
    }

    private static void join(File picture, File sound, File into, boolean webm) throws Exception {
        MediaMuxer muxer = new MediaMuxer(into.getPath(), webm
                ? MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM : MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        MediaExtractor[] from = {new MediaExtractor(), new MediaExtractor()};
        try {
            from[0].setDataSource(picture.getPath());
            from[1].setDataSource(sound.getPath());
            int[] track = new int[2];
            for (int i = 0; i < 2; i++) {
                MediaFormat format = from[i].getTrackFormat(0);
                from[i].selectTrack(0);
                track[i] = muxer.addTrack(format);
            }
            muxer.start();
            ByteBuffer buffer = ByteBuffer.allocate(8 << 20);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                // the earlier of the two next, so the file is interleaved
                long a = from[0].getSampleTime(), b = from[1].getSampleTime();
                if (a < 0 && b < 0) break;
                int i = b < 0 || (a >= 0 && a <= b) ? 0 : 1;
                info.size = from[i].readSampleData(buffer, 0);
                info.offset = 0;
                info.presentationTimeUs = from[i].getSampleTime();
                info.flags = (from[i].getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(track[i], buffer, info);
                from[i].advance();
            }
            muxer.stop();
        } finally {
            muxer.release();
            from[0].release();
            from[1].release();
        }
    }

    private static String mime(String container, boolean audioOnly) {
        if (audioOnly) return "audio/mp4";
        return container.equals("webm") ? "video/webm" : "video/mp4";
    }

    private void publish(File file, String name, String mime) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KitsuTube");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        try (InputStream in = new FileInputStream(file); OutputStream out = getContentResolver().openOutputStream(uri)) {
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        } catch (Exception broken) {
            getContentResolver().delete(uri, null, null);
            throw broken;
        }
        values.clear();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        getContentResolver().update(uri, values, null, null);
    }
}
