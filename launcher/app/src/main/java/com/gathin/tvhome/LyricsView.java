package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Music mode's lyrics: the current line large and bright, the lines around it smaller and fading with
 * distance, the column gliding to keep the current line just above the middle.
 *
 * Smooth on a TV's GPU: every line is laid out once at two sizes, and a change of line is a crossfade
 * between them plus a glide (never text scaled frame by frame, which re-renders every glyph), with no
 * text shadows. Between changes it redraws only ten times a second to notice the next line.
 */
final class LyricsView extends View {

    private final float d;
    private final TextPaint bigPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final TextPaint smallPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final List<Lyrics.Line> lines = new ArrayList<>();
    private final List<StaticLayout> big = new ArrayList<>(), small = new ArrayList<>();
    private final List<Float> tops = new ArrayList<>();   // y of each line's slot in the column
    private LongSupplier position;
    private int laidOutWidth = -1;
    private float scroll = Float.NaN;   // column y now at the anchor
    private float lit = -1;             // eased index of the current line, for the crossfade
    private long last;

    LyricsView(Context ctx) {
        super(ctx);
        d = ctx.getResources().getDisplayMetrics().density;
        float sp = ctx.getResources().getDisplayMetrics().scaledDensity;
        Typeface tf;
        try {
            tf = ctx.getResources().getFont(R.font.outfit);
        } catch (RuntimeException e) {
            tf = Typeface.DEFAULT;
        }
        for (TextPaint p : new TextPaint[]{bigPaint, smallPaint}) {
            p.setColor(0xFFFFFFFF);
            p.setTypeface(tf);
            p.setFontVariationSettings("'wght' 600");
        }
        bigPaint.setTextSize(31 * sp);
        smallPaint.setTextSize(24 * sp);
    }

    void setLines(List<Lyrics.Line> l, boolean synced, LongSupplier position) {
        lines.clear();
        if (l != null) for (Lyrics.Line x : l) if (!x.text.isEmpty() || synced) lines.add(x);
        this.position = position;
        laidOutWidth = -1;
        scroll = Float.NaN;
        lit = -1;
        last = 0;
        invalidate();
    }

    private void layoutLines(int width) {
        big.clear();
        small.clear();
        tops.clear();
        float y = 0, gap = 20 * d;
        for (Lyrics.Line l : lines) {
            // An empty synced line is a pause: a small "•••" keeps the rhythm visible.
            String text = l.text.isEmpty() ? "•  •  •" : l.text;
            StaticLayout b = StaticLayout.Builder.obtain(text, 0, text.length(), bigPaint, width)
                    .setLineSpacing(0, 1.04f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
            StaticLayout s = StaticLayout.Builder.obtain(text, 0, text.length(), smallPaint, width)
                    .setLineSpacing(0, 1.04f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
            big.add(b);
            small.add(s);
            tops.add(y);
            y += b.getHeight() + gap;   // slots fit the large size, so nothing shifts when a line lights up
        }
        laidOutWidth = width;
    }

    private int currentIndex(long pos) {
        int i = -1;
        for (int k = 0; k < lines.size(); k++) {
            if (lines.get(k).time <= pos + 250) i = k;   // a quarter second early reads as on time
            else break;
        }
        return Math.max(0, i);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (lines.isEmpty() || getWidth() == 0) return;
        if (getWidth() != laidOutWidth) layoutLines(getWidth());

        long now = System.nanoTime();
        float dt = last == 0 ? 1 / 60f : Math.min(1 / 20f, (now - last) / 1e9f);
        last = now;
        int cur = currentIndex(position == null ? 0 : position.getAsLong());
        float target = tops.get(cur) + big.get(cur).getHeight() / 2f;
        if (Float.isNaN(scroll)) scroll = target;
        if (lit < 0) lit = cur;
        scroll += (target - scroll) * Math.min(1f, dt * 6f);   // glide
        lit += (cur - lit) * Math.min(1f, dt * 8f);           // crossfade
        boolean moving = Math.abs(target - scroll) > 0.5f || Math.abs(cur - lit) > 0.005f;
        if (!moving) {
            scroll = target;
            lit = cur;
        }

        float anchor = getHeight() * 0.42f;
        for (int i = 0; i < big.size(); i++) {
            StaticLayout b = big.get(i), s = small.get(i);
            float slotTop = anchor + tops.get(i) - scroll;
            if (slotTop > getHeight() || slotTop + b.getHeight() < 0) continue;
            float near = Math.max(0f, 1f - Math.abs(i - lit));   // 1 on the current line, 0 a line away
            float dist = Math.abs(slotTop + b.getHeight() / 2f - anchor) / getHeight();
            float dim = Math.max(0.1f, 0.4f - dist * 0.6f) * (i < cur ? 0.8f : 1f);   // sung lines step back
            if (near > 0.01f) {
                bigPaint.setAlpha(Math.round(255 * near));
                c.save();
                c.translate(0, slotTop);
                b.draw(c);
                c.restore();
            }
            if (near < 0.99f) {
                smallPaint.setAlpha(Math.round(255 * dim * (1f - near)));
                c.save();
                c.translate(0, slotTop + (b.getHeight() - s.getHeight()) / 2f);
                s.draw(c);
                c.restore();
            }
        }
        if (moving) postInvalidateOnAnimation();
        else postInvalidateDelayed(100);   // just watch for the next line
    }
}
