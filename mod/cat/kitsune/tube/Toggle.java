/*
 * KitsuTube (GPL-3.0). An on/off switch.
 */
package cat.kitsune.tube;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

final class Toggle extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float unit;
    private boolean on;
    private float slide;

    Toggle(Context context, boolean on) {
        super(context);
        this.on = on;
        this.slide = on ? 1 : 0;
        this.unit = context.getResources().getDisplayMetrics().density;
    }

    void set(boolean value) {
        if (value == on) return;
        on = value;
        ObjectAnimator.ofFloat(this, "slide", slide, value ? 1 : 0).setDuration(220).start();
    }

    /** Used by the animator. */
    public void setSlide(float value) {
        slide = value;
        invalidate();
    }

    @Override
    protected void onMeasure(int width, int height) {
        setMeasuredDimension(Math.round(50 * unit), Math.round(30 * unit));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        boolean terminal = Style.get(getContext()) == Style.TERMINAL;
        float w = getWidth(), h = getHeight();
        float corner = terminal ? 3 * unit : h / 2;
        int off = Style.night(getContext()) ? 0xFF4A484F : 0xFFCBC7D1;
        paint.setColor(Style.mix(off, Style.accent(getContext()), slide));
        canvas.drawRoundRect(0, 0, w, h, corner, corner, paint);
        float knob = h / 2 - 4 * unit, x = h / 2 + (w - h) * slide;
        paint.setColor(on ? Style.onAccent(getContext()) : 0xFFFFFFFF);
        if (terminal) canvas.drawRect(x - knob, h / 2 - knob, x + knob, h / 2 + knob, paint);
        else canvas.drawCircle(x, h / 2, knob + 1.5f * unit * slide, paint);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(on);
    }
}
