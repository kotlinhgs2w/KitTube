/*
 * KitsuTube (GPL-3.0). The optics below are a port to AGSL of the glass shader of
 * liquidglass by Yassine Bouane, https://github.com/ybouane/liquidglass (MIT):
 * the rounded-box distance, the bevel height, the refraction through two
 * surfaces, the chromatic fringe, the Fresnel term, speculars and rim.
 */
package cat.kitsune.tube;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

/** A floating pane of liquid glass behind the bottom bar, showing what is under it. */
final class Glass extends Drawable {

    private static final String SHADER = ""
            + "uniform shader content;\n"
            + "uniform float2 origin;\n"
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float zRadius;\n"
            + "uniform float tint;\n"
            + "float rrSDF(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + float2(r);\n"
            + "  return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;\n"
            + "}\n"
            + "float bevel(float d, float z) {\n"
            + "  if (d <= 0.0) return 0.0;\n"
            + "  if (d >= z) return z;\n"
            + "  return sqrt(d * (2.0 * z - d));\n"
            + "}\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 half_ = size * 0.5;\n"
            + "  float2 p = xy - origin - half_;\n"
            + "  float r = min(radius, min(half_.x, half_.y));\n"
            + "  float sdf = rrSDF(p, half_, r);\n"
            + "  float mask = 1.0 - smoothstep(-1.5, 0.5, sdf);\n"
            + "  if (mask <= 0.0) return half4(0.0);\n"
            + "  float inside = -sdf;\n"
            + "  float edge = smoothstep(min(half_.x, half_.y) * 0.35, 0.0, inside);\n"
            + "  float e = 2.0;\n"
            + "  float hR = bevel(-rrSDF(p + float2(e, 0.0), half_, r), zRadius);\n"
            + "  float hL = bevel(-rrSDF(p - float2(e, 0.0), half_, r), zRadius);\n"
            + "  float hU = bevel(-rrSDF(p + float2(0.0, e), half_, r), zRadius);\n"
            + "  float hD = bevel(-rrSDF(p - float2(0.0, e), half_, r), zRadius);\n"
            + "  float2 grad = float2(hR - hL, hU - hD) / (2.0 * e);\n"
            + "  float3 N = normalize(float3(-grad, 1.0));\n"
            + "  float depth = smoothstep(0.0, zRadius, inside);\n"
            // refraction: in and out of a biconvex pane, plus a little magnification
            + "  float refrPow = 1.0 - 1.0 / 1.5;\n"
            + "  float thick = bevel(inside, zRadius) * 2.0 / max(zRadius * 2.0, 1.0);\n"
            + "  float2 refr = grad * refrPow;\n"
            + "  float2 shift = (refr * 2.0 + refr * thick * 0.5) * 0.69 * 30.0;\n"
            + "  shift += -p / max(half_, float2(1.0)) * 0.69 * 4.0 * depth;\n"
            + "  float2 base = xy + shift;\n"
            + "  float2 ca = N.xy * 0.05 * 18.0 * (edge * 0.7 + 0.3) * 2.0;\n"
            + "  half3 col = half3(content.eval(base + ca).r, content.eval(base).g, content.eval(base - ca).b);\n"
            + "  col = mix(col, half3(half(tint)), 0.55);\n"
            + "  float fres = pow(1.0 - abs(N.z), 4.0);\n"
            + "  float3 V = float3(0.0, 0.0, 1.0);\n"
            + "  float sp = pow(max(dot(N, normalize(normalize(float3(0.4, -0.7, 1.0)) + V)), 0.0), 90.0)\n"
            + "           + pow(max(dot(N, normalize(normalize(float3(-0.3, 0.5, 1.0)) + V)), 0.0), 50.0) * 0.3;\n"
            + "  float stroke = smoothstep(-2.5, -1.5, sdf) * (1.0 - smoothstep(-1.0, 0.0, sdf));\n"
            + "  stroke *= 0.4 + 0.6 * (0.5 - 0.5 * p.y / half_.y);\n"
            + "  float rim = edge * 0.05 + smoothstep(5.0, 0.0, -sdf) * 0.03 + stroke * 0.45;\n"
            + "  col += half3(half(sp * 0.25 + rim + fres * 0.05));\n"
            + "  col = mix(col, half3(1.0), half(fres * 0.2));\n"
            + "  return half4(col, 1.0) * half(mask);\n"
            + "}\n";

    private final ViewGroup owner;
    private final android.content.Context tone;
    private final RenderNode node = new RenderNode("kitsutube-glass");
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF panel = new RectF();
    private RuntimeShader shader;
    private boolean drawing;

    Glass(ViewGroup owner, android.content.Context tone) {
        this.owner = owner;
        this.tone = tone;
    }

    static boolean supported() {
        return Build.VERSION.SDK_INT >= 33;
    }

    @Override
    public void draw(Canvas canvas) {
        if (drawing) return;
        float unit = owner.getResources().getDisplayMetrics().density;
        panel.set(getBounds());
        panel.inset(8 * unit, unit);
        float radius = panel.height() / 2f;
        boolean night = Style.night(tone);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(night ? 0xFF202124 : 0xFFF4F4F6);
        paint.setShadowLayer(10 * unit, 0, 2 * unit, 0x55000000);
        boolean optics = supported() && canvas.isHardwareAccelerated()
                && panel.width() >= 1 && panel.height() >= 1;
        if (!optics) {
            paint.setAlpha(0xE0);
            canvas.drawRoundRect(panel, radius, radius, paint);
            paint.clearShadowLayer();
            return;
        }
        canvas.drawRoundRect(panel, radius, radius, paint);
        paint.clearShadowLayer();
        record(unit, night);
        canvas.drawRenderNode(node);
    }

    /** Draw the views under the bar into our own node and run the lens over it. */
    private void record(float unit, boolean night) {
        int pad = Math.round(24 * unit);
        int left = Math.round(panel.left) - pad, top = Math.round(panel.top) - pad;
        int width = Math.round(panel.width()) + pad * 2, height = Math.round(panel.height()) + pad * 2;
        node.setPosition(left, top, left + width, top + height);
        RecordingCanvas into = node.beginRecording(width, height);
        drawing = true;
        try {
            into.drawColor(night ? 0xFF0F0F0F : Color.WHITE);
            ViewGroup parent = (ViewGroup) owner.getParent();
            // only what is drawn before the bar, so the bar never draws itself
            for (int i = 0; i < parent.getChildCount(); i++) {
                View below = parent.getChildAt(i);
                if (below == owner) break;
                if (below.getVisibility() != View.VISIBLE) continue;
                int save = into.save();
                into.translate(below.getLeft() + below.getTranslationX() - owner.getLeft() - left,
                        below.getTop() + below.getTranslationY() - owner.getTop() - top);
                below.draw(into);
                into.restoreToCount(save);
            }
        } finally {
            drawing = false;
            node.endRecording();
        }
        if (shader == null) shader = new RuntimeShader(SHADER);
        shader.setFloatUniform("origin", pad, pad);
        shader.setFloatUniform("size", panel.width(), panel.height());
        shader.setFloatUniform("radius", panel.height() / 2f);
        shader.setFloatUniform("zRadius", 18 * unit);
        shader.setFloatUniform("tint", night ? 0.1f : 0.98f);
        node.setRenderEffect(RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"),
                RenderEffect.createBlurEffect(3 * unit, 3 * unit, Shader.TileMode.CLAMP)));
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
