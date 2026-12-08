package com.opencheps.vision;

import com.opencheps.util.Side;

/**
 * Tracks FEN metadata only when the session began from a known standard start
 * position and every observed move can be identified. Mid-game image imports
 * deliberately keep castling/en-passant metadata unknown.
 */
public final class FenMetadataTracker {
    private static final int WHITE_KING_SIDE = 1;
    private static final int WHITE_QUEEN_SIDE = 2;
    private static final int BLACK_KING_SIDE = 4;
    private static final int BLACK_QUEEN_SIDE = 8;

    private int rights;
    private String enPassant = "-";
    private int halfmoveClock;
    private int fullmoveNumber = 1;
    private boolean complete;

    public void resetToInitialPosition() {
        rights = WHITE_KING_SIDE | WHITE_QUEEN_SIDE
                | BLACK_KING_SIDE | BLACK_QUEEN_SIDE;
        enPassant = "-";
        halfmoveClock = 0;
        fullmoveNumber = 1;
        complete = true;
    }

    public void resetUnknown() {
        rights = 0;
        enPassant = "-";
        halfmoveClock = 0;
        fullmoveNumber = 1;
        complete = false;
    }

    public boolean isComplete() { return complete; }

    public String castlingRights() {
        if (rights == 0) return "-";
        StringBuilder value = new StringBuilder();
        if ((rights & WHITE_KING_SIDE) != 0) value.append('K');
        if ((rights & WHITE_QUEEN_SIDE) != 0) value.append('Q');
        if ((rights & BLACK_KING_SIDE) != 0) value.append('k');
        if ((rights & BLACK_QUEEN_SIDE) != 0) value.append('q');
        return value.toString();
    }

    public String enPassantTarget() { return enPassant; }
    public int halfmoveClock() { return halfmoveClock; }
    public int fullmoveNumber() { return fullmoveNumber; }

    public void recordMove(char[][] previousView, char[][] currentView,
                           Side bottomSide, Side mover, MoveAnalyzer.Kind kind) {
        if (!complete || previousView == null || currentView == null
                || bottomSide == null || mover == null
                || kind == MoveAnalyzer.Kind.UNKNOWN || kind == MoveAnalyzer.Kind.NONE) {
            return;
        }

        char[][] previous = bottomSide == Side.BLACK
                ? FenBuilder.flip(previousView) : previousView;
        char[][] current = bottomSide == Side.BLACK
                ? FenBuilder.flip(currentView) : currentView;

        int[] from = null, to = null, kingFrom = null, kingTo = null;
        char capturedPiece = '.';

        for (int row = 0; row < 8; row++) {
            for (int file = 0; file < 8; file++) {
                char before = normalize(previous[row][file]);
                char after = normalize(current[row][file]);
                if (before == after) continue;

                if (before != '.' && after == '.' && belongsTo(before, mover)) {
                    int[] square = {row, file};
                    if (Character.toLowerCase(before) == 'k') kingFrom = square;
                    else if (from == null) from = square;
                }

                if (before != '.' && !belongsTo(before, mover)
                        && after != '.' && belongsTo(after, mover)) {
                    capturedPiece = before;
                }

                if (after != '.' && belongsTo(after, mover)
                        && (before == '.' || !belongsTo(before, mover))) {
                    int[] square = {row, file};
                    if (Character.toLowerCase(after) == 'k') kingTo = square;
                    else if (to == null) to = square;
                }
            }
        }

        // A king can move normally or castle; both use its source/destination.
        if (kingFrom != null) from = kingFrom;
        if (kingTo != null) to = kingTo;
        if (from == null || to == null) {
            resetUnknown();
            return;
        }

        char movingPiece = normalize(previous[from[0]][from[1]]);
        int capturedRow = to[0];
        int capturedFile = to[1];

        if (kind == MoveAnalyzer.Kind.EN_PASSANT) {
            // The captured pawn is beside the destination, not on it.
            capturedRow = to[0] + (mover == Side.WHITE ? 1 : -1);
            capturedFile = to[1];
            capturedPiece = normalize(previous[capturedRow][capturedFile]);
        }

        if (Character.toLowerCase(movingPiece) == 'k') {
            if (mover == Side.WHITE) rights &= ~(WHITE_KING_SIDE | WHITE_QUEEN_SIDE);
            else rights &= ~(BLACK_KING_SIDE | BLACK_QUEEN_SIDE);
        } else if (Character.toLowerCase(movingPiece) == 'r') {
            clearRookRight(movingPiece, from[0], from[1]);
        }
        if (Character.toLowerCase(capturedPiece) == 'r') {
            clearRookRight(capturedPiece, capturedRow, capturedFile);
        }

        enPassant = "-";
        boolean pawnMove = Character.toLowerCase(movingPiece) == 'p';
        if (pawnMove && from[1] == to[1] && Math.abs(from[0] - to[0]) == 2) {
            int targetRow = (from[0] + to[0]) / 2;
            enPassant = "" + (char) ('a' + from[1]) + (8 - targetRow);
        }
        halfmoveClock = pawnMove || capturedPiece != '.'
                ? 0 : halfmoveClock + 1;
        if (mover == Side.BLACK) fullmoveNumber++;
    }

    private void clearRookRight(char rook, int row, int file) {
        if (rook == 'R' && row == 7 && file == 7) rights &= ~WHITE_KING_SIDE;
        else if (rook == 'R' && row == 7 && file == 0) rights &= ~WHITE_QUEEN_SIDE;
        else if (rook == 'r' && row == 0 && file == 7) rights &= ~BLACK_KING_SIDE;
        else if (rook == 'r' && row == 0 && file == 0) rights &= ~BLACK_QUEEN_SIDE;
    }

    private boolean belongsTo(char piece, Side side) {
        return piece != '.' && (Character.isUpperCase(piece)
                ? side == Side.WHITE : side == Side.BLACK);
    }

    private char normalize(char piece) { return piece == 0 ? '.' : piece; }
}
