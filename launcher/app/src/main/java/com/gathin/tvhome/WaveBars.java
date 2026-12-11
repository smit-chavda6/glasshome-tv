package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/**
 * The Now playing card's sound wave: soft rounded bars that rise and fall from a centre line, each on
 * two slow sine waves so the motion never repeats visibly. Playing, they dance; paused, they settle into
 * a flat row of dots. Android does not give a launcher the real audio level, so this follows the beat
 * of nothing in particular, like most TV and phone players do.
 */
final class WaveBars extends View {

    private static final int BARS = 5;
    private static final float[] SPEED = {5.1f, 6.7f, 4.3f, 7.4f, 5.8f};
    private static final float[] PHASE = {0f, 1.7f, 3.1f, 0.9f, 2.4f};

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean playing;
    private float amp;          // 0 flat .. 1 full motion, eases towards the target
    private int color = 0xFFFFFFFF;
    private long start = System.nanoTime(), last;

    WaveBars(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
    }

    void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        last = 0;
        postInvalidateOnAnimation();
    }

    /** The artwork's colour; the bars run from white at the top into it. */
    void setColor(int color) {
        this.color = color;
        paint.setShader(null);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        paint.setShader(null);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = last == 0 ? 1 / 60f : Math.min(1 / 20f, (now - last) / 1e9f);
        last = now;
        float target = playing ? 1f : 0f;
        amp += (target - amp) * Math.min(1f, dt * 6f);

        float w = getWidth(), h = getHeight(), mid = h / 2f;
        if (paint.getShader() == null && h > 0) {
            paint.setShader(new LinearGradient(0, 0, 0, h, 0xFFFFFFFF, color | 0xFF000000, Shader.TileMode.MIRROR));
        }
        float bar = 3.2f * density;
        float gap = (w - BARS * bar) / (BARS - 1);
        float min = bar;   // paused: a round dot
        float t = (now - start) / 1e9f;
        for (int i = 0; i < BARS; i++) {
            float a = 0.5f + 0.5f * (float) Math.sin(t * SPEED[i] + PHASE[i]);
            float b = 0.5f + 0.5f * (float) Math.sin(t * SPEED[i] * 0.43f + PHASE[i] * 1.9f);
            float level = 0.18f + 0.82f * a * (0.55f + 0.45f * b);
            float bh = min + (h - min) * level * amp;
            float x = i * (bar + gap);
            c.drawRoundRect(x, mid - bh / 2, x + bar, mid + bh / 2, bar / 2, bar / 2, paint);
        }
        if (playing || amp > 0.01f) postInvalidateOnAnimation();
    }
}
