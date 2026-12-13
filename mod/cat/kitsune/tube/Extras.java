/*
 * KitsuTube (GPL-3.0). The lock, clean links, watch statistics and the things
 * drawn over the app.
 */
package cat.kitsune.tube;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.WeakHashMap;

final class Extras implements Application.ActivityLifecycleCallbacks {

    private static final long DAY = 24L * 3600 * 1000;

    private int started;
    private long since;
    private boolean changing, listening;
    static boolean locked;
    private final WeakHashMap<View, Overlay> overlays = new WeakHashMap<>();

    static void install(Application app) {
        locked = hasPin(app);
        app.registerActivityLifecycleCallbacks(new Extras());
    }

    // ----------------------------------------------------------------- lock

    static boolean hasPin(Context c) {
        return Style.prefs(c).getString("pin", null) != null;
    }

    static void setPin(Context c, String pin) {
        SharedPreferences.Editor edit = Style.prefs(c).edit();
        if (pin == null) edit.remove("pin");
        else edit.putString("pin", digest(pin));
        edit.apply();
    }

    static boolean checkPin(Context c, String pin) {
        return digest(pin).equals(Style.prefs(c).getString("pin", null));
    }

    private static String digest(String pin) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("kitsutube:" + pin).getBytes(StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder();
            for (byte one : hash) text.append(String.format("%02x", one & 0xff));
            return text.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // ------------------------------------------------------------ statistics

    static String day(int ago) {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(System.currentTimeMillis() - ago * DAY));
    }

    static void count(Context c, String what, int more) {
        SharedPreferences stats = c.getSharedPreferences("kitsutube_stats", Context.MODE_PRIVATE);
        String key = what + day(0);
        stats.edit().putInt(key, stats.getInt(key, 0) + more).apply();
    }

    static int total(Context c, String what, int ago) {
        return c.getSharedPreferences("kitsutube_stats", Context.MODE_PRIVATE).getInt(what + day(ago), 0);
    }

    // ----------------------------------------------------------- clean links

    private static final String[] TRACKING = {"si", "feature", "pp", "app", "source_ve_path", "embeds_referring_euri",
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content"};

    /** The same link without what only says who shared it; null when there was nothing to take out. */
    static String clean(String text) {
        if (text == null || !text.matches("https?://\\S+")) return null;
        Uri link = Uri.parse(text);
        String host = link.getHost();
        if (host == null || !(host.equals("youtu.be") || host.equals("youtube.com") || host.endsWith(".youtube.com"))) {
            return null;
        }
        Uri.Builder kept = link.buildUpon().clearQuery();
        boolean cut = false;
        for (String name : link.getQueryParameterNames()) {
            boolean drop = false;
            for (String tracking : TRACKING) drop |= tracking.equals(name);
            if (drop) {
                cut = true;
                continue;
            }
            for (String value : link.getQueryParameters(name)) kept.appendQueryParameter(name, value);
        }
        return cut ? kept.build().toString() : null;
    }

    private void watchClipboard(Context context) {
        if (listening) return;
        listening = true;
        ClipboardManager board = context.getSystemService(ClipboardManager.class);
        board.addPrimaryClipChangedListener(() -> {
            if (!Style.prefs(context).getBoolean("cleanlinks", true)) return;
            ClipData clip = board.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) return;
            String cleaned = clean(clip.getItemAt(0).getText().toString());
            if (cleaned != null) board.setPrimaryClip(ClipData.newPlainText("link", cleaned));
        });
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    public void onActivityStarted(Activity activity) {
        if (started++ == 0 && !changing) {
            since = SystemClock.elapsedRealtime();
            if (hasPin(activity)) locked = true;
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        changing = activity.isChangingConfigurations();
        if (--started == 0) {
            count(activity, "seconds_", (int) ((SystemClock.elapsedRealtime() - since) / 1000));
            since = SystemClock.elapsedRealtime();
        }
    }

    @Override
    public void onActivityResumed(Activity activity) {
        if (activity instanceof LockActivity) return;
        Watch.context = activity.getApplicationContext();
        watchClipboard(activity.getApplicationContext());
        if (locked && hasPin(activity)) {
            activity.startActivity(new Intent(activity, LockActivity.class));
        }
        if (activity.getClass().getName().startsWith("cat.kitsune.")) return;
        Chrome.attach(activity);
        overlay(activity);
    }

    private void overlay(Activity activity) {
        View root = activity.getWindow().getDecorView();
        if (!(root instanceof ViewGroup)) return;
        SharedPreferences own = Style.prefs(activity);
        boolean cat = own.getBoolean("cat", false), dots = own.getBoolean("dots_motion", false);
        boolean burn = own.getBoolean("burn", false);
        Overlay over = overlays.get(root);
        if (!cat && !dots && !burn) {
            if (over != null) {
                ((ViewGroup) root).removeView(over);
                overlays.remove(root);
                root.setTranslationX(0f);
            }
            return;
        }
        if (over == null) {
            over = new Overlay(activity);
            overlays.put(root, over);
            ((ViewGroup) root).addView(over, new ViewGroup.LayoutParams(-1, -1));
        }
        over.set(cat, dots, burn);
    }

    /** Drawn above everything; touches go through it. */
    private static final class Overlay extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private boolean cat, dots, burn;
        private float at;
        private int minute;

        Overlay(Context context) {
            super(context);
            unit = context.getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(boolean cat, boolean dots, boolean burn) {
            this.cat = cat;
            this.dots = dots;
            this.burn = burn;
            bringToFront();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (dots) {
                paint.setColor(0x80808080);
                for (int i = 1; i <= 5; i++) {
                    float y = getHeight() * i / 6f;
                    canvas.drawCircle(9 * unit, y, 4 * unit, paint);
                    canvas.drawCircle(getWidth() - 9 * unit, y, 4 * unit, paint);
                }
            }
            if (cat) {
                paint.setTextSize(30 * unit);
                paint.setColor(0xFF000000);
                float way = getWidth() + 80 * unit;
                at = (at + unit * 0.9f) % (way * 2);
                boolean back = at > way;
                float x = (back ? way * 2 - at : at) - 40 * unit;
                float y = getHeight() - 110 * unit - 3 * unit * Math.abs((float) Math.sin(at / (9 * unit)));
                canvas.save();
                // the cat looks left, so it is mirrored on the way right
                if (!back) canvas.scale(-1f, 1f, x + 18 * unit, y);
                canvas.drawText("🐈", x, y, paint);
                canvas.restore();
                postInvalidateDelayed(33);
            }
            if (burn) {
                // a few pixels once a minute, so nothing sits on the same ones for hours
                int now = (int) (SystemClock.elapsedRealtime() / 60000);
                if (now != minute) {
                    minute = now;
                    getRootView().setTranslationX((now % 5 - 2) * 1.5f);
                }
                postInvalidateDelayed(30000);
            }
        }
    }

    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    @Override public void onActivityDestroyed(Activity a) {}
}
