package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.view.View;

import java.util.Arrays;

/**
 * A depth wallpaper's front layer: the scenery with the sky cut out (photo-fg.webp), drawn over the
 * clock so peaks and trees stand in front of its digits. The method is couch-tv's scenes
 * (github.com/Seagey/couch-tv, MIT, Copyright (c) 2026 Seagey), redrawn natively here.
 *
 * The cut-out's pixels are the photo's own, so it is drawn only inside the clock's box: everywhere
 * else it would cover the photo with itself, and the dock and pills must stay on top.
 */
final class DepthLayer extends View {

    private final Bitmap fg;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dst = new Rect(), clip = new Rect(), ink = new Rect();
    private final int[] at = new int[2], here = new int[2];
    /** The cut-out at a quarter of its size: true where there is scenery (alpha at least half). */
    private final boolean[] solid;
    private final int gw, gh;
    /**
     * Per column of that grid, where the solid scenery starts: the first row with scenery all the way down
     * for 8% of the height (gh when none). Thin things, a gate's beams, wires, branches, are drawn in
     * front of the clock but don't decide where it goes.
     */
    private final int[] skyline;
    private static final int STEP = 4;
    private View clock;

    DepthLayer(Context ctx, Bitmap fg, int dimPercent) {
        super(ctx);
        this.fg = fg;
        // The wallpaper's dimming veil, on the scenery only (SRC_ATOP keeps the sky transparent).
        if (dimPercent > 0) {
            int a = Math.round(255 * Math.min(100, dimPercent) / 100f);
            paint.setColorFilter(new PorterDuffColorFilter(a << 24, PorterDuff.Mode.SRC_ATOP));
        }
        gw = fg.getWidth() / STEP;
        gh = fg.getHeight() / STEP;
        solid = new boolean[gw * gh];
        int[] row = new int[fg.getWidth()];
        for (int y = 0; y < gh; y++) {
            fg.getPixels(row, 0, row.length, 0, y * STEP, row.length, 1);
            for (int x = 0; x < gw; x++) solid[y * gw + x] = (row[x * STEP] >>> 24) >= 128;
        }
        skyline = findSkyline();
        setWillNotDraw(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The view the scenery is drawn over (the clock). */
    void cover(View v) {
        clock = v;
        invalidate();
    }

    private int[] findSkyline() {
        int run = Math.max(2, gh * 8 / 100);
        int[] line = new int[gw];
        for (int x = 0; x < gw; x++) {
            line[x] = gh;
            int streak = 0;
            for (int y = gh - 1; y >= 0; y--) {   // from the bottom up: the top of the last long solid run
                streak = solid[y * gw + x] ? streak + 1 : 0;
                if (streak >= run) line[x] = y;
            }
        }
        return line;
    }

    /**
     * Where the scenery starts under screen columns x0..x1 of this view, in its pixels: at `share` of the
     * columns, highest first (0.5 is the median; 0.25 is where the tallest quarter of the scenery reaches).
     */
    float skylineY(float x0, float x1, float share) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return -1;
        int a = clamp(Math.round(x0 / w * skyline.length)), b = clamp(Math.round(x1 / w * skyline.length));
        if (b <= a) return -1;
        int[] part = Arrays.copyOfRange(skyline, a, b);
        Arrays.sort(part);
        return part[Math.min(part.length - 1, (int) (part.length * share))] * (float) h / gh;
    }

    /**
     * How much of the worst-hidden digit the scenery really covers, 0 to 1 (its share of the digit's box),
     * with the digits' ink spanning top..bottom and each digit's columns in `bands` (pairs of x in this
     * view's pixels). A thin crossbar over a digit hides little of it; a head hides most.
     */
    float worstCover(float[] bands, float top, float bottom) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || bottom <= top) return 1f;
        int y0 = Math.max(0, Math.round(top / h * gh)), y1 = Math.min(gh, Math.round(bottom / h * gh));
        if (y1 <= y0) return 0f;
        float worst = 0f;
        for (int b = 0; b + 1 < bands.length; b += 2) {
            int a = clamp(Math.round(bands[b] / w * gw)), z = clamp(Math.round(bands[b + 1] / w * gw));
            if (z <= a) continue;
            int hit = 0;
            for (int y = y0; y < y1; y++) for (int x = a; x < z; x++) if (solid[y * gw + x]) hit++;
            worst = Math.max(worst, hit / (float) ((z - a) * (y1 - y0)));
        }
        return worst;
    }

    private int clamp(int x) {
        return Math.max(0, Math.min(gw, x));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (clock == null || clock.getVisibility() != VISIBLE || clock.getWidth() == 0) return;
        clock.getLocationInWindow(at);
        getLocationInWindow(here);
        // Only over the digits' ink, as couch-tv's cut-out only crosses the digits: the clock's box is
        // much taller (Antonio's line height), and the date above and the dock below must stay in front.
        int top = at[1] - here[1], left = at[0] - here[0];
        if (clock instanceof android.widget.TextView) {
            android.widget.TextView t = (android.widget.TextView) clock;
            t.getPaint().getTextBounds("0123456789", 0, 10, ink);
            int pad = Math.round(t.getTextSize() * 0.02f);
            clip.set(left, top + t.getBaseline() + ink.top - pad, left + clock.getWidth(),
                    top + t.getBaseline() + ink.bottom + pad);
        } else {
            clip.set(left, top, left + clock.getWidth(), top + clock.getHeight());
        }
        dst.set(0, 0, getWidth(), getHeight());
        canvas.save();
        canvas.clipRect(clip);
        canvas.drawBitmap(fg, null, dst, paint);
        canvas.restore();
    }
}
