package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;

/**
 * Music mode's background: the artwork's colours as large soft blobs of light that drift slowly and
 * blend into each other (like Apple Music's animated backgrounds). Drawn into a small bitmap and scaled
 * up with filtering, which is both the blur and cheap enough for a TV's GPU; about 30 frames a second.
 * A new palette melts in over a second and a half instead of cutting.
 */
final class AmbientBackground extends View {

    private static final int BLOBS = 5;
    private static final int W = 160, H = 90;
    // Each blob drifts on its own slow paths (radians per second) so the picture never repeats visibly.
    private static final float[] SX = {0.11f, 0.17f, 0.08f, 0.14f, 0.2f};
    private static final float[] SY = {0.13f, 0.09f, 0.16f, 0.07f, 0.12f};
    private static final float[] SR = {0.07f, 0.05f, 0.09f, 0.06f, 0.08f};
    private static final float[] PH = {0f, 1.9f, 3.7f, 5.1f, 2.6f};

    private final Bitmap small = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    private final Canvas sc = new Canvas(small);
    private final Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint up = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Rect src = new Rect(0, 0, W, H), dst = new Rect();
    private final int[] from = new int[BLOBS + 1], to = new int[BLOBS + 1], now = new int[BLOBS + 1];
    private final RadialGradient[] shaders = new RadialGradient[BLOBS];
    private final int[] shaderColor = new int[BLOBS];
    private float mix = 1f;   // 0 = from, 1 = to
    private final long start = System.nanoTime();
    private long last;
    private boolean running;
    /** Paused: the colours drift at a fraction of the speed and lose a little of their glow. */
    private boolean calm;
    private float speed = 1f, phase;

    AmbientBackground(Context ctx) {
        super(ctx);
        int[] grey = {0xFF2A2F3A, 0xFF3A3346, 0xFF233642, 0xFF40303A, 0xFF2E3A33, 0xFF101216};
        System.arraycopy(grey, 0, to, 0, grey.length);
        System.arraycopy(grey, 0, now, 0, grey.length);
    }

    /** Colours from the artwork (or, without one, from the app's colour); fades in from the current ones. */
    void setPalette(Bitmap cover, int accent) {
        int[] p = cover != null ? fromCover(cover) : fromAccent(accent);
        System.arraycopy(now, 0, from, 0, now.length);
        System.arraycopy(p, 0, to, 0, p.length);
        mix = 0f;
        invalidate();
    }

    void setCalm(boolean on) {
        calm = on;
        animate().alpha(on ? 0.7f : 1f).setDuration(800).start();
    }

    void setRunning(boolean on) {
        running = on;
        last = 0;
        if (on) invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        long t0 = System.nanoTime();
        float dt = last == 0 ? 1 / 30f : Math.min(0.1f, (t0 - last) / 1e9f);
        last = t0;
        if (mix < 1f) mix = Math.min(1f, mix + dt / 1.5f);
        float e = mix * mix * (3 - 2 * mix);
        for (int i = 0; i < now.length; i++) now[i] = lerp(from[i], to[i], e);

        speed += ((calm ? 0.12f : 1f) - speed) * Math.min(1f, dt * 2f);
        phase += dt * speed;
        float t = phase;
        sc.drawColor(now[BLOBS]);   // the base: the palette's darkest
        for (int i = 0; i < BLOBS; i++) {
            float x = W * (0.5f + 0.42f * (float) Math.sin(t * SX[i] + PH[i]));
            float y = H * (0.5f + 0.38f * (float) Math.cos(t * SY[i] + PH[i] * 1.3f));
            float r = W * (0.55f + 0.14f * (float) Math.sin(t * SR[i] + PH[i] * 0.7f)) * (1f + pulse(i));
            if (shaders[i] == null || shaderColor[i] != now[i]) {
                // A unit blob, moved and sized with the canvas; rebuilt only while the colours change.
                shaders[i] = new RadialGradient(0, 0, 1f,
                        new int[]{now[i], (now[i] & 0x00FFFFFF) | 0x8C000000, now[i] & 0x00FFFFFF},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
                shaderColor[i] = now[i];
            }
            blob.setShader(shaders[i]);
            sc.save();
            sc.translate(x, y);
            sc.scale(r, r);
            sc.drawCircle(0, 0, 1f, blob);
            sc.restore();
        }
        dst.set(0, 0, getWidth(), getHeight());
        c.drawBitmap(small, src, dst, up);
        if (running) postInvalidateDelayed(33);
    }

    /** About 96 beats a minute, each blob a little behind the last, fading out while paused. */
    private float pulse(int i) {
        float wall = (System.nanoTime() - start) / 1e9f;
        float beat = (float) Math.pow(0.5 + 0.5 * Math.sin(wall * 2 * Math.PI * 1.6 - i * 0.6), 6);
        return 0.05f * beat * Math.max(0f, (speed - 0.12f) / 0.88f);
    }

    // ---- palettes ------------------------------------------------------------------------------------

    /** Up to five distinct, lively colours from the cover, darkened enough for white text on top. */
    private static int[] fromCover(Bitmap cover) {
        Bitmap s = Bitmap.createScaledBitmap(cover, 8, 8, true);
        int[] px = new int[64];
        s.getPixels(px, 0, 8, 0, 0, 8, 8);
        float[][] hsv = new float[64][3];
        Integer[] order = new Integer[64];
        for (int i = 0; i < 64; i++) {
            Color.colorToHSV(px[i], hsv[i]);
            order[i] = i;
        }
        // Liveliest first: saturated and not too dark.
        java.util.Arrays.sort(order, (a, b) -> Float.compare(score(hsv[b]), score(hsv[a])));
        int[] out = new int[BLOBS + 1];
        float[][] picked = new float[BLOBS][];
        int n = 0;
        for (int k = 0; k < 64 && n < BLOBS; k++) {
            float[] h = hsv[order[k]];
            boolean distinct = true;
            for (int j = 0; j < n; j++) if (hueGap(h[0], picked[j][0]) < 22 && Math.abs(h[2] - picked[j][2]) < 0.25f) distinct = false;
            if (distinct) picked[n++] = h.clone();
        }
        for (int j = n; j < BLOBS; j++) {   // too few distinct colours: neighbours of the first
            float[] h = picked[0] != null ? picked[0].clone() : new float[]{220, 0.3f, 0.4f};
            h[0] = (h[0] + (j % 2 == 0 ? 24 : -24) * (j / 2 + 1) + 360) % 360;
            picked[j] = h;
        }
        for (int j = 0; j < BLOBS; j++) out[j] = tame(picked[j]);
        float[] base = picked[0].clone();
        base[1] = Math.min(base[1], 0.5f);
        base[2] = 0.2f;
        out[BLOBS] = Color.HSVToColor(base);
        return out;
    }

    private static int[] fromAccent(int accent) {
        float[] h = new float[3];
        Color.colorToHSV(accent, h);
        int[] out = new int[BLOBS + 1];
        float[] shifts = {0, 28, -28, 52, -52};
        for (int i = 0; i < BLOBS; i++) {
            float[] x = h.clone();
            x[0] = (x[0] + shifts[i] + 360) % 360;
            x[2] = 0.5f + 0.1f * (i % 2);
            out[i] = tame(x);
        }
        float[] base = h.clone();
        base[2] = 0.1f;
        out[BLOBS] = Color.HSVToColor(base);
        return out;
    }

    private static float score(float[] h) {
        return h[1] * 0.75f + Math.min(h[2], 0.85f) * 0.35f - (h[2] < 0.15f ? 1f : 0f);
    }

    /** Lively but calm: enough colour to glow, dark enough that white text stays easy to read. */
    private static int tame(float[] h) {
        float[] x = h.clone();
        x[1] = Math.max(0.42f, Math.min(0.9f, x[1] * 1.2f));
        x[2] = Math.max(0.45f, Math.min(0.78f, x[2] * 0.95f));
        return Color.HSVToColor(x);
    }

    private static float hueGap(float a, float b) {
        float d = Math.abs(a - b) % 360;
        return d > 180 ? 360 - d : d;
    }

    private static int lerp(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }
}
