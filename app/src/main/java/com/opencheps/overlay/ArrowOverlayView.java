package com.opencheps.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Full-screen, non-interactive overlay for clear board-aligned move suggestions. */
@SuppressLint("ViewConstructor")
public class ArrowOverlayView extends View {
    public static class Arrow {
        public final float sx, sy, ex, ey;
        public final int color;
        public final float widthPx;
        public final String label;

        public Arrow(float sx, float sy, float ex, float ey,
                     int color, float widthPx, String label) {
            this.sx = sx;
            this.sy = sy;
            this.ex = ex;
            this.ey = ey;
            this.color = color;
            this.widthPx = widthPx;
            this.label = label;
        }
    }

    private final List<Arrow> arrows = new ArrayList<>();
    private Rect boardBounds;
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shaft = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sourceRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path headPath = new Path();

    public ArrowOverlayView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);

        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeCap(Paint.Cap.ROUND);
        halo.setStrokeJoin(Paint.Join.ROUND);
        halo.setColor(0xC9000000);

        shaft.setStyle(Paint.Style.STROKE);
        shaft.setStrokeCap(Paint.Cap.ROUND);
        shaft.setStrokeJoin(Paint.Join.ROUND);

        head.setStyle(Paint.Style.FILL);
        sourceRing.setStyle(Paint.Style.STROKE);
        targetRing.setStyle(Paint.Style.STROKE);
        badge.setStyle(Paint.Style.FILL);
        badgeText.setStyle(Paint.Style.FILL);
        badgeText.setTextAlign(Paint.Align.CENTER);
        badgeText.setTypeface(android.graphics.Typeface.create(
                "sans-serif", android.graphics.Typeface.BOLD));
    }

    public void setArrows(List<Arrow> values) {
        arrows.clear();
        if (values != null) {
            int count = Math.min(3, values.size());
            for (int i = 0; i < count; i++) arrows.add(values.get(i));
        }
        postInvalidateOnAnimation();
    }

    public void setBoardBounds(Rect bounds) {
        boardBounds = bounds == null ? null : new Rect(bounds);
        postInvalidateOnAnimation();
    }

    /** Kept for service compatibility; board frames are intentionally not drawn. */
    public void setBoardFrameColor(int ignored) {
        postInvalidateOnAnimation();
    }

    public void clearArrowsOnly() {
        arrows.clear();
        postInvalidateOnAnimation();
    }

    public void clearAll() {
        arrows.clear();
        boardBounds = null;
        postInvalidateOnAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (arrows.isEmpty()) return;

        float square = boardBounds == null ? 0f
                : Math.min(boardBounds.width(), boardBounds.height()) / 8f;
        int save = canvas.save();
        if (boardBounds != null && !boardBounds.isEmpty()) {
            canvas.clipRect(boardBounds);
        }

        for (Arrow arrow : arrows) drawArrow(canvas, arrow, square);
        canvas.restoreToCount(save);
    }

    private void drawArrow(Canvas canvas, Arrow arrow, float square) {
        float dx = arrow.ex - arrow.sx;
        float dy = arrow.ey - arrow.sy;
        float distance = (float) Math.hypot(dx, dy);
        if (distance < 3f) return;

        float ux = dx / distance;
        float uy = dy / distance;
        float px = -uy;
        float py = ux;
        float width = Math.max(dp(3), arrow.widthPx);
        float cell = square > 0 ? square : distance * 0.5f;
        float headLength = Math.min(cell * 0.36f, Math.max(dp(12), width * 4.1f));
        float headHalfWidth = Math.max(width * 1.5f, headLength * 0.48f);
        float sourceGap = Math.max(width * 1.2f, cell * 0.105f);
        float targetGap = Math.max(headLength * 0.72f, cell * 0.17f);

        float sx = arrow.sx + ux * sourceGap;
        float sy = arrow.sy + uy * sourceGap;
        float ex = arrow.ex - ux * targetGap;
        float ey = arrow.ey - uy * targetGap;

        halo.setStrokeWidth(width + dp(3));
        shaft.setStrokeWidth(width);
        shaft.setColor(arrow.color);
        head.setColor(arrow.color);
        canvas.drawLine(sx, sy, ex, ey, halo);
        canvas.drawLine(sx, sy, ex, ey, shaft);

        float tipX = arrow.ex - ux * Math.max(width, cell * 0.055f);
        float tipY = arrow.ey - uy * Math.max(width, cell * 0.055f);
        float baseX = tipX - ux * headLength;
        float baseY = tipY - uy * headLength;
        headPath.reset();
        headPath.moveTo(tipX, tipY);
        headPath.lineTo(baseX + px * headHalfWidth, baseY + py * headHalfWidth);
        headPath.lineTo(baseX - px * headHalfWidth, baseY - py * headHalfWidth);
        headPath.close();

        halo.setStyle(Paint.Style.FILL);
        halo.setColor(0xB8000000);
        canvas.drawPath(headPath, halo);
        halo.setStyle(Paint.Style.STROKE);
        head.setColor(arrow.color);
        canvas.drawPath(headPath, head);

        float sourceRadius = Math.max(dp(5), cell * 0.105f);
        float targetRadius = Math.max(dp(8), cell * 0.17f);
        sourceRing.setColor(0xEEFFFFFF);
        sourceRing.setStrokeWidth(Math.max(dp(1.5f), width * 0.55f));
        targetRing.setColor(arrow.color);
        targetRing.setStrokeWidth(Math.max(dp(2), width * 0.7f));
        canvas.drawCircle(arrow.sx, arrow.sy, sourceRadius, sourceRing);
        canvas.drawCircle(arrow.ex, arrow.ey, targetRadius, targetRing);

        if (arrow.label != null && !arrow.label.isEmpty()) {
            float badgeRadius = Math.max(dp(6), width * 1.75f);
            float badgeX = arrow.ex + px * cell * 0.24f;
            float badgeY = arrow.ey + py * cell * 0.24f;
            badge.setColor(0xF20C1116);
            canvas.drawCircle(badgeX, badgeY, badgeRadius + dp(1), badge);
            badge.setColor(arrow.color);
            canvas.drawCircle(badgeX, badgeY, badgeRadius, badge);
            badgeText.setColor(0xFF101519);
            badgeText.setTextSize(Math.max(dp(9), badgeRadius * 1.25f));
            Paint.FontMetrics metrics = badgeText.getFontMetrics();
            float baseline = badgeY - (metrics.ascent + metrics.descent) * 0.5f;
            canvas.drawText(arrow.label, badgeX, baseline, badgeText);
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
