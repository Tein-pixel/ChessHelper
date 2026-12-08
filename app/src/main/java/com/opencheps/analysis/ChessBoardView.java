package com.opencheps.analysis;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/** Lightweight offline chessboard renderer with a selected engine-move arrow. */
public final class ChessBoardView extends View {
    private static final int LIGHT = 0xFFE7E6DB;
    private static final int DARK = 0xFF748B7C;
    private static final int GRID = 0x55333D38;
    private static final int ARROW = 0xFF13C887;

    private final Paint squarePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint piecePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coordinatePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowHead = new Path();

    private char[][] pieces = new char[8][8];
    private String selectedMove = "";

    public ChessBoardView(Context context) { super(context); init(); }
    public ChessBoardView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public ChessBoardView(Context context, AttributeSet attrs, int style) {
        super(context, attrs, style);
        init();
    }

    private void init() {
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        piecePaint.setTextAlign(Paint.Align.CENTER);
        piecePaint.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        outlinePaint.setTextAlign(Paint.Align.CENTER);
        outlinePaint.setTypeface(piecePaint.getTypeface());
        coordinatePaint.setTextSize(dp(9));
        coordinatePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        coordinatePaint.setColor(0xFF536257);
        gridPaint.setColor(GRID);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(0.55f));
        arrowPaint.setColor(ARROW);
        arrowPaint.setStyle(Paint.Style.STROKE);
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);
        arrowPaint.setStrokeJoin(Paint.Join.ROUND);
        haloPaint.setColor(0xD9000000);
        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeCap(Paint.Cap.ROUND);
        markerPaint.setColor(ARROW);
        markerPaint.setStyle(Paint.Style.STROKE);
    }

    public void setPosition(String fen, String moveUci) {
        selectedMove = moveUci == null ? "" : moveUci;
        pieces = new char[8][8];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) pieces[r][f] = '.';
        }
        if (fen != null) {
            String[] fields = fen.trim().split("\\s+");
            if (fields.length > 0) {
                String[] ranks = fields[0].split("/");
                if (ranks.length == 8) {
                    for (int row = 0; row < 8; row++) {
                        int file = 0;
                        for (int i = 0; i < ranks[row].length() && file < 8; i++) {
                            char token = ranks[row].charAt(i);
                            if (token >= '1' && token <= '8') file += token - '0';
                            else if ("prnbqkPRNBQK".indexOf(token) >= 0) {
                                pieces[row][file++] = token;
                            }
                        }
                    }
                }
            }
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float side = Math.min(getWidth() - dp(12), getHeight() - dp(12));
        if (side <= 0) return;
        float left = (getWidth() - side) * 0.5f;
        float top = (getHeight() - side) * 0.5f;
        float cell = side / 8f;

        for (int row = 0; row < 8; row++) {
            for (int file = 0; file < 8; file++) {
                float l = left + file * cell;
                float t = top + row * cell;
                squarePaint.setColor(((row + file) & 1) == 0 ? LIGHT : DARK);
                canvas.drawRect(l, t, l + cell, t + cell, squarePaint);
                canvas.drawRect(l, t, l + cell, t + cell, gridPaint);
                drawPiece(canvas, pieces[row][file], l + cell * 0.5f, t + cell * 0.53f, cell);
            }
        }

        drawCoordinates(canvas, left, top, side, cell);
        if (selectedMove.matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) {
            drawMove(canvas, selectedMove, left, top, cell);
        }
    }

    private void drawPiece(Canvas canvas, char piece, float cx, float cy, float cell) {
        if (piece == '.' || piece == 0) return;
        String glyph = glyph(piece);
        float size = cell * 0.76f;
        piecePaint.setTextSize(size);
        outlinePaint.setTextSize(size);
        Paint.FontMetrics fm = piecePaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) * 0.5f;

        if (Character.isUpperCase(piece)) {
            outlinePaint.setStyle(Paint.Style.STROKE);
            outlinePaint.setStrokeWidth(dp(1.5f));
            outlinePaint.setColor(0xFF26342B);
            canvas.drawText(glyph, cx, baseline, outlinePaint);
            piecePaint.setStyle(Paint.Style.FILL);
            piecePaint.setColor(0xFFF9F8F0);
            piecePaint.setShadowLayer(dp(1.5f), 0, dp(1), 0x77000000);
            canvas.drawText(glyph, cx, baseline, piecePaint);
            piecePaint.clearShadowLayer();
        } else {
            outlinePaint.setStyle(Paint.Style.STROKE);
            outlinePaint.setStrokeWidth(dp(1.6f));
            outlinePaint.setColor(0xFFF3F0E5);
            canvas.drawText(glyph, cx, baseline, outlinePaint);
            piecePaint.setStyle(Paint.Style.FILL);
            piecePaint.setColor(0xFF1D2521);
            canvas.drawText(glyph, cx, baseline, piecePaint);
        }
    }

    private String glyph(char piece) {
        switch (piece) {
            case 'K': return "♔";
            case 'Q': return "♕";
            case 'R': return "♖";
            case 'B': return "♗";
            case 'N': return "♘";
            case 'P': return "♙";
            case 'k': return "♚";
            case 'q': return "♛";
            case 'r': return "♜";
            case 'b': return "♝";
            case 'n': return "♞";
            case 'p': return "♟";
            default: return "";
        }
    }

    private void drawCoordinates(Canvas canvas, float left, float top, float side, float cell) {
        coordinatePaint.setTextAlign(Paint.Align.CENTER);
        for (int file = 0; file < 8; file++) {
            canvas.drawText(String.valueOf((char) ('a' + file)),
                    left + (file + 0.5f) * cell, top + side + dp(10), coordinatePaint);
        }
        coordinatePaint.setTextAlign(Paint.Align.RIGHT);
        for (int row = 0; row < 8; row++) {
            canvas.drawText(String.valueOf(8 - row),
                    left - dp(3), top + (row + 0.5f) * cell + dp(3), coordinatePaint);
        }
    }

    private void drawMove(Canvas canvas, String move, float left, float top, float cell) {
        int fromFile = move.charAt(0) - 'a';
        int fromRank = 8 - (move.charAt(1) - '0');
        int toFile = move.charAt(2) - 'a';
        int toRank = 8 - (move.charAt(3) - '0');
        float sx = left + (fromFile + 0.5f) * cell;
        float sy = top + (fromRank + 0.5f) * cell;
        float ex = left + (toFile + 0.5f) * cell;
        float ey = top + (toRank + 0.5f) * cell;
        float dx = ex - sx;
        float dy = ey - sy;
        float distance = (float) Math.hypot(dx, dy);
        if (distance < 2f) return;
        float ux = dx / distance;
        float uy = dy / distance;
        float px = -uy;
        float py = ux;
        float width = Math.max(dp(4), cell * 0.105f);
        float headLength = cell * 0.31f;
        float headWidth = cell * 0.20f;

        haloPaint.setStrokeWidth(width + dp(3));
        arrowPaint.setStrokeWidth(width);
        canvas.drawLine(sx, sy, ex - ux * cell * 0.12f,
                ey - uy * cell * 0.12f, haloPaint);
        canvas.drawLine(sx, sy, ex - ux * cell * 0.12f,
                ey - uy * cell * 0.12f, arrowPaint);

        float tipX = ex - ux * cell * 0.04f;
        float tipY = ey - uy * cell * 0.04f;
        float baseX = tipX - ux * headLength;
        float baseY = tipY - uy * headLength;
        arrowHead.reset();
        arrowHead.moveTo(tipX, tipY);
        arrowHead.lineTo(baseX + px * headWidth, baseY + py * headWidth);
        arrowHead.lineTo(baseX - px * headWidth, baseY - py * headWidth);
        arrowHead.close();
        squarePaint.setColor(ARROW);
        canvas.drawPath(arrowHead, squarePaint);

        markerPaint.setStrokeWidth(dp(2.5f));
        canvas.drawCircle(sx, sy, cell * 0.13f, markerPaint);
        canvas.drawCircle(ex, ey, cell * 0.18f, markerPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
