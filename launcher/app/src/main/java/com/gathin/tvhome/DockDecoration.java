package com.gathin.tvhome;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Draws the macOS style translucent band behind the dock row and spaces its square icons.
 */
public class DockDecoration extends RecyclerView.ItemDecoration {

    private final int dockSize;
    private final float density;
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    /** Band padding around the icons. */
    static final float PAD_DP = 14f;

    DockDecoration(int dockSize, float density) {
        this.dockSize = dockSize;
        this.density = density;
        band.setColor(0x24FFFFFF);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(density);
        edge.setColor(0x38FFFFFF);
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        // The gap between icons is part of each item's width (see AppAdapter), not an offset here.
        outRect.top = (int) (6 * density);
        outRect.bottom = (int) (12 * density);
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        boolean any = false;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            View card = child.findViewById(R.id.card);
            if (card == null) continue;
            float l = child.getLeft() + card.getLeft() + child.getTranslationX();
            float t = child.getTop() + card.getTop() + child.getTranslationY();
            float r = l + card.getWidth();
            float b = t + card.getHeight();
            if (!any) {
                rect.set(l, t, r, b);
                any = true;
            } else {
                rect.union(l, t, r, b);
            }
        }
        if (!any) return;
        float pad = PAD_DP * density;
        // The capsule is a pill: a little more room at its round ends.
        rect.inset(-pad - (AppAdapter.CAPSULE ? 8 * density : 0), -pad);
        // A scrolled dock has icons past its ends: the band stays the width of the list.
        float half = density / 2f;
        rect.left = Math.max(rect.left, half);
        rect.right = Math.min(rect.right, parent.getWidth() - half);
        if (AppAdapter.CAPSULE) {
            // Liquid glass: a slightly brighter pill whose rim catches the light along the top.
            float radius = rect.height() / 2f;
            band.setColor(0x2EFFFFFF);
            edge.setColor(0xFFFFFFFF);
            edge.setShader(new android.graphics.LinearGradient(0, rect.top, 0, rect.bottom,
                    0x8CFFFFFF, 0x1AFFFFFF, android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(rect, radius, radius, band);
            c.drawRoundRect(rect, radius, radius, edge);
            return;
        }
        float radius = 0.225f * AppAdapter.DOCK_DP * density + pad;
        c.drawRoundRect(rect, radius, radius, band);
        c.drawRoundRect(rect, radius, radius, edge);
    }
}
