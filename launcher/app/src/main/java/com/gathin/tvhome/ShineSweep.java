package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;

/**
 * The capsule dock's focus shine (focus style: shine sweep): when an icon takes focus, a soft diagonal
 * streak of light glides across it once, like light passing over glass. It is drawn in the icon's
 * overlay, so the icon's round outline clips it to the circle.
 */
final class ShineSweep extends android.graphics.drawable.Drawable {

    private static final long DELAY_MS = 110;     // let the lift start first
    private static final long DURATION_MS = 1800;
    private static final float ANGLE = 22f;       // degrees from vertical
    private static final float BAND = 0.56f;      // streak width, as a share of the icon

    private final View card;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress = -1f;                 // -1: idle
    private ValueAnimator anim;
    private int shaderWidth;

    private ShineSweep(View card) {
        this.card = card;
    }

    /** The sweep for this icon, created and added to its overlay on first use. */
    static ShineSweep on(View card) {
        Object tag = card.getTag(R.id.card);
        if (tag instanceof ShineSweep) return (ShineSweep) tag;
        ShineSweep s = new ShineSweep(card);
        card.setTag(R.id.card, s);
        card.getOverlay().add(s);
        return s;
    }

    void play() {
        stop();
        if (card.getWidth() == 0) return;
        setBounds(0, 0, card.getWidth(), card.getHeight());
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setStartDelay(DELAY_MS);
        anim.setDuration(DURATION_MS);
        anim.setInterpolator(new PathInterpolator(0.4f, 0f, 0.3f, 1f));    // glides, easing out as it leaves
        anim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidateSelf();
            card.invalidate();
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                progress = -1f;
                card.invalidate();
            }
        });
        anim.start();
    }

    void stop() {
        if (anim != null) anim.cancel();
        anim = null;
        if (progress >= 0f) {
            progress = -1f;
            card.invalidate();
        }
    }

    @Override
    public void draw(@NonNull Canvas c) {
        if (progress < 0f) return;
        Rect b = getBounds();
        float w = b.width(), h = b.height();
        float band = w * BAND;
        int bw = Math.max(1, Math.round(band));
        if (bw != shaderWidth) {
            // Clear at the edges, brightest in the middle: a soft streak, not a hard bar.
            paint.setShader(new LinearGradient(0, 0, bw, 0,
                    new int[]{0x00FFFFFF, 0x6EFFFFFF, 0xF2FFFFFF, 0x6EFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.3f, 0.5f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            shaderWidth = bw;
        }
        // From fully off the left edge to fully off the right edge.
        float x = -band - w * 0.25f + (w * 1.5f + band) * progress;
        // Bright on the way in, fading a little as it leaves.
        paint.setAlpha(Math.round(255 * (1f - 0.2f * progress)));
        c.save();
        c.rotate(ANGLE, b.exactCenterX(), b.exactCenterY());
        c.translate(b.left + x, 0);
        c.drawRect(0, b.top - h, band, b.bottom + h, paint);
        c.restore();
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
