package app.speakerswitch;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Approximation of the HyperOS 4 "soft glass" pill: a flat translucent/white fill,
 * a faint vertical sheen, a rim that is a touch darker at the top and brighter at the bottom,
 * and a feathered outer edge. In solid mode it is just a flat stadium shape.
 */
final class SoftGlassDrawable extends Drawable {
    private final Paint feather = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF tmp = new RectF();

    private final int fill;
    private final float opacity;   // 0..1, multiplies every alpha
    private final boolean soft;
    private final float margin;    // transparent space reserved around the pill for the feather
    private final float stroke;

    SoftGlassDrawable(int fill, float opacity, boolean soft, float marginPx, float strokePx) {
        this.fill = fill;
        this.opacity = opacity;
        this.soft = soft;
        this.margin = marginPx;
        this.stroke = strokePx;
        rimP.setStyle(Paint.Style.STROKE);
        rimP.setStrokeWidth(strokePx);
    }

    private static int a(int alpha, float op) {
        return Math.max(0, Math.min(255, Math.round(alpha * op)));
    }

    private static int argb(int alpha, int r, int g, int b) {
        return (alpha << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        rect.set(b.left + margin, b.top + margin, b.right - margin, b.bottom - margin);
        float top = rect.top, bottom = rect.bottom;
        if (soft && bottom > top) {
            sheenP.setShader(new LinearGradient(0, top, 0, bottom,
                    argb(0x00, 255, 255, 255), argb(a(0x2A, opacity), 255, 255, 255), Shader.TileMode.CLAMP));
            rimP.setShader(new LinearGradient(0, top, 0, bottom,
                    new int[]{argb(a(0x38, opacity), 0, 0, 0), argb(0x00, 0, 0, 0), argb(a(0xAA, opacity), 255, 255, 255)},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(Canvas c) {
        float rad = Math.min(rect.width(), rect.height()) / 2f;
        if (soft) {
            // feathered outer edge
            for (int i = 3; i >= 1; i--) {
                feather.setColor(argb(a(9, opacity), 0, 0, 0));
                tmp.set(rect);
                tmp.inset(-margin * i / 3f, -margin * i / 3f);
                float r = Math.min(tmp.width(), tmp.height()) / 2f;
                c.drawRoundRect(tmp, r, r, feather);
            }
        }
        int fa = a((fill >>> 24), opacity);
        fillP.setColor((fa << 24) | (fill & 0x00FFFFFF));
        c.drawRoundRect(rect, rad, rad, fillP);
        if (soft) {
            c.drawRoundRect(rect, rad, rad, sheenP);
            tmp.set(rect);
            tmp.inset(stroke / 2f, stroke / 2f);
            float r = Math.min(tmp.width(), tmp.height()) / 2f;
            c.drawRoundRect(tmp, r, r, rimP);
        }
    }

    @Override
    public void getOutline(Outline outline) {
        if (soft) { outline.setEmpty(); return; }
        float rad = Math.min(rect.width(), rect.height()) / 2f;
        outline.setRoundRect((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom, rad);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
