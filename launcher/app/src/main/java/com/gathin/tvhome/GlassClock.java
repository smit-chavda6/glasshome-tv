package com.gathin.tvhome;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextClock;

/**
 * Lock-screen "liquid glass" text without a blur: a translucent fill that fades from bright at the top
 * to see-through at the bottom (the ambient glow shows through), a specular top edge, and a soft halo.
 * Two passes of the normal text draw, so it costs about the same as plain text.
 */
public class GlassClock extends TextClock {

    private LinearGradient fill;
    private LinearGradient rim;
    private int shaderHeight = -1;
    private Shader shadow;
    private int shadowShaderAlpha = -1;
    /** Alpha of the dark drop shadow under the text (Home settings: Clock shadow); 0 draws none. */
    private int shadowAlpha = 0x66;

    /** A depth wallpaper's frosted copy (photo-glass.jpg) the digits are filled with; null for the white glass. */
    private android.graphics.Bitmap photoFill;
    private android.graphics.BitmapShader photoFillShader;
    private final android.graphics.Matrix photoMatrix = new android.graphics.Matrix();
    private final int[] at = new int[2];

    /**
     * A depth wallpaper's clock, drawn the way couch-tv draws its scene clock (github.com/Seagey/couch-tv,
     * MIT, .gclock in tv-home/web/app.css): the frosted copy of the photo behind each digit (white
     * glass when the scene has none), a diagonal sheen, then a faint white body with a thin bright rim.
     */
    private boolean scene, darkGlass, lightGlass;

    void setScene(boolean on) {
        scene = on;
        invalidate();
    }

    /**
     * A pale sky (fog, haze, overcast): white glass would vanish into it, so the frosted fill is darkened
     * to 46% with less colour, the sheen dropped and the rim made brighter, couch-tv's fog scene
     * (.s-fog .gclock in its app.css).
     */
    void setDarkGlass(boolean on) {
        darkGlass = on;
        invalidate();
    }

    /**
     * A mid-dark, colourful sky (dusk, a purple sunset): the frosted copy is the sky's own colour, so the
     * digits melt into it. Lift the fill towards white, as couch-tv's night scene brightens its glass.
     */
    void setLightGlass(boolean on) {
        lightGlass = on;
        invalidate();
    }

    private static final android.graphics.ColorMatrixColorFilter LIGHTEN = new android.graphics.ColorMatrixColorFilter(
            new float[]{0.75f, 0, 0, 0, 95, 0, 0.75f, 0, 0, 95, 0, 0, 0.75f, 0, 95, 0, 0, 0, 1, 0});

    private static final android.graphics.ColorMatrixColorFilter DARKEN;
    static {
        android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
        m.setSaturation(0.8f);
        android.graphics.ColorMatrix b = new android.graphics.ColorMatrix();
        b.setScale(0.46f, 0.46f, 0.46f, 0.85f);
        m.postConcat(b);
        DARKEN = new android.graphics.ColorMatrixColorFilter(m);
    }

    private void drawScene(Canvas canvas, TextPaint p) {
        float w = getWidth(), h = getHeight(), ts = getTextSize();
        // The fill: the frosted photo, or near-white glass.
        p.setShader(photoFill != null ? photoShader() : solid(0xF2FFFFFF));
        if (darkGlass) p.setColorFilter(DARKEN);
        else if (lightGlass && photoFill != null) p.setColorFilter(LIGHTEN);
        super.onDraw(canvas);
        p.setColorFilter(null);
        if (darkGlass) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, ts * 0.0036f));
            p.setShader(solid(0x99FFFFFF));
            super.onDraw(canvas);
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            return;
        }
        // The sheen, couch-tv's linear-gradient(160deg, white 55% 0%, clear 38%, clear 70%, white 22% 100%).
        double a = Math.toRadians(160);
        float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
        float len = Math.abs(w * dx) + Math.abs(h * dy);
        p.setShader(new LinearGradient(w / 2 - dx * len / 2, h / 2 - dy * len / 2, w / 2 + dx * len / 2,
                h / 2 + dy * len / 2, new int[]{0x8CFFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x38FFFFFF},
                new float[]{0f, 0.38f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        super.onDraw(canvas);
        // The rim: a faint white body and a thin outline (0.09rem at a 25rem clock).
        p.setShader(solid(0x1AFFFFFF));
        super.onDraw(canvas);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, ts * 0.0036f));
        p.setShader(solid(0x8CFFFFFF));
        super.onDraw(canvas);
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
    }

    /** A plain colour as a shader: TextView resets the paint colour on every draw. */
    private static Shader solid(int color) {
        return new LinearGradient(0, 0, 0, 1, color, color, Shader.TileMode.CLAMP);
    }

    void setPhotoFill(android.graphics.Bitmap glass) {
        photoFill = glass;
        photoFillShader = glass == null ? null
                : new android.graphics.BitmapShader(glass, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        invalidate();
    }

    /** The frosted copy stretched over the whole screen, shifted so this view shows the part behind it. */
    private Shader photoShader() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        View root = getRootView();
        int sw = root.getWidth() > 0 ? root.getWidth() : dm.widthPixels;
        int sh = root.getHeight() > 0 ? root.getHeight() : dm.heightPixels;
        getLocationInWindow(at);
        photoMatrix.setScale(sw / (float) photoFill.getWidth(), sh / (float) photoFill.getHeight());
        photoMatrix.postTranslate(-at[0], -at[1]);
        photoFillShader.setLocalMatrix(photoMatrix);
        return photoFillShader;
    }

    void setShadowStrength(int percent) {
        shadowAlpha = Math.round(0xCC * Math.max(0, Math.min(100, percent)) / 100f);
        invalidate();
    }

    public GlassClock(Context context, AttributeSet attrs) {
        super(context, attrs);
        setTextColor(0xFFFFFFFF);   // the shaders carry the colour; white keeps their alpha as is
        setFontFeatureSettings("tnum");   // equal-width digits, so the time doesn't shift as it ticks
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int h = getHeight();
        boolean small = getTextSize() < TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 40, getResources().getDisplayMetrics());
        if (h != shaderHeight) {
            shaderHeight = h;
            float top = getPaddingTop(), bottom = h - getPaddingBottom();
            // A gentle fade only: a steep one turns the lower half of the digits grey and muddy. Small text
            // (the date) is near-solid, as a gradient across a 19sp line just reads as dim.
            fill = new LinearGradient(0, top, 0, bottom,
                    small ? new int[]{0xF7FFFFFF, 0xF7FFFFFF, 0xF7FFFFFF}
                            : new int[]{0xFFFFFFFF, 0xF2FFFFFF, 0xC7FFFFFF},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            rim = new LinearGradient(0, top, 0, bottom,
                    new int[]{0xB3FFFFFF, 0x00FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP);
        }
        TextPaint p = getPaint();
        p.setStyle(Paint.Style.FILL);
        // couch-tv's scene clock has a light shadow of its own: drop-shadow(0 6px 28px rgba(0,0,0,.16)).
        // Small text (the date) gets a light, tight shadow: a strong blurred one smudges thin letters.
        int shadowA = scene ? 0x29 : small ? Math.min(shadowAlpha, 0x66) : shadowAlpha;
        if (shadowA > 0) {
            // Drop shadow: a soft, dark copy of the text drawn a little lower, under the glass passes.
            // Invisible on black; on a bright wallpaper it lifts the text off the background. (A shader, not
            // the paint colour, because TextView resets the colour on every draw.)
            if (shadow == null || shadowShaderAlpha != shadowA) {
                shadowShaderAlpha = shadowA;
                shadow = new LinearGradient(0, 0, 0, 1, shadowA << 24, shadowA << 24, Shader.TileMode.CLAMP);
            }
            p.setShader(shadow);
            p.setMaskFilter(new BlurMaskFilter(Math.max(1f, getTextSize() / 14f), BlurMaskFilter.Blur.NORMAL));
            canvas.save();
            canvas.translate(0, getTextSize() / 40f);
            super.onDraw(canvas);
            canvas.restore();
            p.setMaskFilter(null);
        }
        if (scene) {
            drawScene(canvas, p);
            return;
        }
        // Body: translucent, fading towards the bottom, with a faint halo.
        p.setShader(darkGlass ? solid(0xE0303030) : fill);   // dark text on a pale depth sky
        if (!small) p.setShadowLayer(getTextSize() / 7f, 0, 0, 0x24FFFFFF);   // small text stays crisp
        super.onDraw(canvas);
        p.clearShadowLayer();
        if (small) {
            p.setShader(null);
            return;
        }
        // Specular: the top of each glyph again, nudged up a hair, so its upper edges catch the light.
        // (A stroke would trace the font's overlapping contours inside the digits.)
        p.setShader(rim);
        float lift = Math.max(1f, getTextSize() / 110f);
        canvas.save();
        canvas.translate(0, -lift);
        super.onDraw(canvas);
        canvas.restore();
        p.setShader(null);
    }
}
