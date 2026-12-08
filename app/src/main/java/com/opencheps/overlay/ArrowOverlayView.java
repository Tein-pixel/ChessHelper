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
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sourceDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path headPath = new Path();

    public ArrowOverlayView(Context context) {
        super(context);
        setWillNotDraw(false);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        shadow.setStyle(Paint.Style.STROKE);
        shadow.setStrokeCap(Paint.Cap.ROUND);
        shadow.setStrokeJoin(Paint.Join.ROUND);
        shadow.setColor(0x55000000);
        head.setStyle(Paint.Style.FILL);
        sourceDot.setStyle(Paint.Style.FILL);
    }

    public void setArrows(List<Arrow> values) {
        arrows.clear();
        if (values != null) arrows.addAll(values);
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
        for (Arrow arrow : arrows) {
            float width = Math.max(2f, arrow.widthPx);
            double angle = Math.atan2(arrow.ey - arrow.sy, arrow.ex - arrow.sx);

            shadow.setStrokeWidth(width + 2.2f);
            line.setStrokeWidth(width);
            line.setColor(arrow.color);
            head.setColor(arrow.color);
            sourceDot.setColor(arrow.color);

            canvas.drawLine(arrow.sx, arrow.sy, arrow.ex, arrow.ey, shadow);
            canvas.drawLine(arrow.sx, arrow.sy, arrow.ex, arrow.ey, line);

            float headLength = Math.max(7f, width * 2.8f);
            float wingAngle = (float) (Math.PI / 6.5d);
            float leftX = arrow.ex - (float) (Math.cos(angle - wingAngle) * headLength);
            float leftY = arrow.ey - (float) (Math.sin(angle - wingAngle) * headLength);
            float rightX = arrow.ex - (float) (Math.cos(angle + wingAngle) * headLength);
            float rightY = arrow.ey - (float) (Math.sin(angle + wingAngle) * headLength);

            headPath.reset();
            headPath.moveTo(arrow.ex, arrow.ey);
            headPath.lineTo(leftX, leftY);
            headPath.lineTo(rightX, rightY);
            headPath.close();
            canvas.drawPath(headPath, head);

            canvas.drawCircle(arrow.sx, arrow.sy, Math.max(2.8f, width * 0.72f), sourceDot);
        }
    }
}
