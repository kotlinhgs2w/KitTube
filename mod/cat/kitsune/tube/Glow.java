/*
 * KitsuTube (GPL-3.0). Ambient light: the picture goes on past the edges of the
 * video, over the page around it.
 */
package cat.kitsune.tube;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.util.WeakHashMap;

final class Glow extends View implements Runnable {

    static final String[] MODES = {"Выключен", "Свечение", "Видео продолжается"};
    static final String[] MODE_NOTES = {"Только то, что рисует сам YouTube",
            "Мягкий свет цветов кадра вокруг видео", "Кадр отражается от краёв и уходит дальше"};
    static final String[] POWERS = {"Слабая", "Средняя", "Сильная"};
    static final String[] SIZES = {"Узкая", "Средняя", "Широкая"};
    static final String[] SOFTNESS = {"Чёткая", "Мягкая", "Очень мягкая"};

    private static final int WIDE = 160, HIGH = 90;
    private static final WeakHashMap<View, Glow> glows = new WeakHashMap<>();

    static int mode(Context c) { return pick(c, "ambient", MODES, 2); }
    static int power(Context c) { return pick(c, "ambient_power", POWERS, 1); }
    static int size(Context c) { return pick(c, "ambient_size", SIZES, 1); }
    static int softness(Context c) { return pick(c, "ambient_soft", SOFTNESS, 1); }

    private static int pick(Context c, String key, String[] from, int fallback) {
        int value = Style.prefs(c).getInt(key, fallback);
        return value >= 0 && value < from.length ? value : fallback;
    }

    /** Called each time a YouTube screen comes back, so a changed setting is seen. */
    static void attach(Activity activity) {
        View root = activity.getWindow().getDecorView();
        if (!(root instanceof ViewGroup)) return;
        Glow glow = glows.get(root);
        if (mode(activity) == 0) {
            if (glow != null) {
                glow.stop();
                ((ViewGroup) root).removeView(glow);
                glows.remove(root);
            }
            return;
        }
        if (glow == null) {
            glow = new Glow(activity);
            glows.put(root, glow);
            ((ViewGroup) root).addView(glow, new ViewGroup.LayoutParams(-1, -1));
        }
        glow.configure(activity);
        glow.start();
    }

    static void detach(Activity activity) {
        Glow glow = glows.get(activity.getWindow().getDecorView());
        if (glow != null) glow.stop();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Bitmap grabbed = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
    private final Bitmap kept = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
    private final Bitmap shown = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888);
    private final Canvas keep = new Canvas(kept);
    private final Paint blend = new Paint();
    private final int[] pixels = new int[WIDE * HIGH], spare = new int[WIDE * HIGH];
    private final Rect video = new Rect();
    private final int[] at = new int[2], own = new int[2];

    private View picture;
    private BitmapShader frame;
    private boolean running, waiting, fresh = true;
    private int mode, power, size, softness;

    private Glow(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void configure(Context c) {
        mode = mode(c);
        power = power(c);
        size = size(c);
        softness = softness(c);
        frame = null;
        fresh = true;
    }

    private void start() {
        running = true;
        handler.removeCallbacks(this);
        handler.post(this);
    }

    private void stop() {
        running = false;
        handler.removeCallbacks(this);
    }

    /** One step: find the video, take a small copy of it, draw again. */
    @Override
    public void run() {
        if (!running) return;
        if (picture == null || !big(picture)) picture = find(getRootView());
        if (picture == null) {
            if (frame != null) {
                frame = null;
                fresh = true;
                invalidate();
            }
            handler.postDelayed(this, 500);
            return;
        }
        picture.getLocationInWindow(at);
        getLocationInWindow(own);
        video.set(at[0] - own[0], at[1] - own[1],
                at[0] - own[0] + picture.getWidth(), at[1] - own[1] + picture.getHeight());
        if (!waiting) grab();
        handler.postDelayed(this, 80);
    }

    private void grab() {
        if (picture instanceof TextureView) {
            if (((TextureView) picture).getBitmap(grabbed) != null) take();
            return;
        }
        SurfaceView surface = (SurfaceView) picture;
        if (!surface.getHolder().getSurface().isValid()) return;
        waiting = true;
        try {
            PixelCopy.request(surface, grabbed, result -> {
                waiting = false;
                if (result == PixelCopy.SUCCESS && running) take();
            }, handler);
        } catch (IllegalArgumentException gone) {
            waiting = false;
        }
    }

    private void take() {
        // part of the new frame over what was there, so the light moves instead of flickering
        blend.setAlpha(fresh ? 255 : 90);
        keep.drawBitmap(grabbed, 0, 0, blend);
        fresh = false;
        kept.getPixels(pixels, 0, WIDE, 0, 0, WIDE, HIGH);
        int radius = (mode == 1 ? new int[] {8, 15, 24} : new int[] {1, 4, 11})[softness];
        for (int pass = 0; pass < 2; pass++) {
            smear(pixels, spare, WIDE, HIGH, 1, WIDE, radius);
            smear(spare, pixels, HIGH, WIDE, WIDE, 1, radius);
        }
        shown.setPixels(pixels, 0, WIDE, 0, 0, WIDE, HIGH);
        // a new shader each time: an old one keeps the picture it was made with
        frame = new BitmapShader(shown, edge(), edge());
        // inside a composed shader the paint's own smoothing is not applied
        if (Build.VERSION.SDK_INT >= 33) frame.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        invalidate();
    }

    private Shader.TileMode edge() {
        return mode == 2 ? Shader.TileMode.MIRROR : Shader.TileMode.CLAMP;
    }

    /** A box blur along one direction. */
    private static void smear(int[] from, int[] to, int length, int lines, int step, int stride, int radius) {
        for (int line = 0; line < lines; line++) {
            int base = line * stride, r = 0, g = 0, b = 0, count = radius * 2 + 1;
            for (int i = -radius; i <= radius; i++) {
                int c = from[base + Math.min(length - 1, Math.max(0, i)) * step];
                r += c >> 16 & 255;
                g += c >> 8 & 255;
                b += c & 255;
            }
            for (int i = 0; i < length; i++) {
                to[base + i * step] = 0xFF000000 | r / count << 16 | g / count << 8 | b / count;
                int in = from[base + Math.min(length - 1, i + radius + 1) * step];
                int out = from[base + Math.max(0, i - radius) * step];
                r += (in >> 16 & 255) - (out >> 16 & 255);
                g += (in >> 8 & 255) - (out >> 8 & 255);
                b += (in & 255) - (out & 255);
            }
        }
    }

    /** The video is the big surface; the small one of the miniplayer is left alone. */
    private boolean big(View view) {
        View root = view.getRootView();
        return view.isAttachedToWindow() && view.isShown()
                && (view.getWidth() >= root.getWidth() * 0.7f || view.getHeight() >= root.getHeight() * 0.7f)
                && view.getHeight() > 0;
    }

    /** The watch page's player, not a preview playing by itself in a feed. */
    private static boolean watched(View view) {
        for (View up = view; up.getParent() instanceof View; up = (View) up.getParent()) {
            int id = up.getId();
            // ids made at run time have no name to ask for
            if (id >>> 24 == 0x7f && "watch_player".equals(up.getResources().getResourceEntryName(id))) return true;
        }
        return false;
    }

    private View find(View view) {
        if ((view instanceof SurfaceView || view instanceof TextureView) && big(view) && watched(view)) return view;
        if (view instanceof ViewGroup && view.getVisibility() == VISIBLE) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (frame == null || picture == null || video.isEmpty()) return;
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        float strength = (dark ? new float[] {0.30f, 0.50f, 0.75f} : new float[] {0.18f, 0.30f, 0.48f})[power];
        float reach = new float[] {0.35f, 0.70f, 1.15f}[size];
        // beside a full-screen video there is only black, with no text to keep readable
        if (getWidth() > getHeight()) strength = Math.min(1f, strength * 1.7f);

        Matrix place = new Matrix();
        place.setScale((float) video.width() / WIDE, (float) video.height() / HIGH);
        place.postTranslate(video.left, video.top);
        // glow is the frame grown about its middle; continuation keeps its scale and folds at the edges
        if (mode == 1) place.postScale(1.25f, 1.25f, video.exactCenterX(), video.exactCenterY());
        frame.setLocalMatrix(place);

        // screen lights up a dark page and leaves white text white; multiply tints a light one
        paint.setBlendMode(dark ? BlendMode.SCREEN : BlendMode.MULTIPLY);
        float gap = getResources().getDisplayMetrics().density * 5;
        float tall = video.height() * reach, wide = video.width() * reach * 0.3f;
        side(canvas, strength, video.left, video.bottom + gap, video.right, video.bottom + gap + tall,
                0, video.bottom + gap, 0, video.bottom + gap + tall);
        side(canvas, strength, video.left, video.top - tall, video.right, video.top,
                0, video.top, 0, video.top - tall);
        side(canvas, strength, video.left - wide, video.top, video.left, video.bottom,
                video.left, 0, video.left - wide, 0);
        side(canvas, strength, video.right, video.top, video.right + wide, video.bottom,
                video.right, 0, video.right + wide, 0);
    }

    /** One side of the video, fading away from the edge at (x0,y0) to nothing at (x1,y1). */
    private void side(Canvas canvas, float strength, float left, float top, float right, float bottom,
                      float x0, float y0, float x1, float y1) {
        if (right <= 0 || left >= getWidth() || bottom <= 0 || top >= getHeight()) return;
        int near = Math.round(strength * 255) << 24;
        LinearGradient fade = new LinearGradient(x0, y0, x1, y1,
                new int[] {near, (int) (strength * 100) << 24, 0}, new float[] {0f, 0.55f, 1f},
                Shader.TileMode.CLAMP);
        paint.setShader(new ComposeShader(frame, fade, PorterDuff.Mode.DST_IN));
        canvas.drawRect(left, top, right, bottom, paint);
    }
}
