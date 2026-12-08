package com.opencheps.vision;

import com.opencheps.util.Side;

/** Structural and check-state validation for orthodox chess positions. */
public final class PositionLegality {
    private PositionLegality() {}

    public static FenBuilder.Validation validate(char[][] board, Side sideToMove) {
        FenBuilder.Validation base = FenBuilder.validate(board);
        if (!base.ok || sideToMove == null) return base;
        Side previousMover = opposite(sideToMove);
        if (isKingInCheck(board, previousMover)) {
            return new FenBuilder.Validation(false,
                    previousMover + " king is attacked while not to move");
        }
        return new FenBuilder.Validation(true, null);
    }

    public static boolean isKingInCheck(char[][] board, Side side) {
        if (!valid(board) || side == null) return false;
        char king = side == Side.WHITE ? 'K' : 'k';
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) {
            if (board[r][f] == king) return isSquareAttacked(board, r, f, opposite(side));
        }
        return false;
    }

    public static boolean isSquareAttacked(char[][] b, int row, int file, Side by) {
        if (!valid(b) || !inside(row, file) || by == null) return false;
        char pawn = by == Side.WHITE ? 'P' : 'p';
        int pawnRow = row + (by == Side.WHITE ? 1 : -1);
        for (int df : new int[]{-1, 1}) {
            int pf = file + df;
            if (inside(pawnRow, pf) && b[pawnRow][pf] == pawn) return true;
        }

        char knight = by == Side.WHITE ? 'N' : 'n';
        int[][] jumps = {{-2,-1},{-2,1},{-1,-2},{-1,2},{1,-2},{1,2},{2,-1},{2,1}};
        for (int[] j : jumps) {
            int r = row + j[0], f = file + j[1];
            if (inside(r, f) && b[r][f] == knight) return true;
        }

        char king = by == Side.WHITE ? 'K' : 'k';
        for (int dr = -1; dr <= 1; dr++) for (int df = -1; df <= 1; df++) {
            if (dr == 0 && df == 0) continue;
            int r = row + dr, f = file + df;
            if (inside(r, f) && b[r][f] == king) return true;
        }

        int[][] rays = {{-1,0},{1,0},{0,-1},{0,1},{-1,-1},{-1,1},{1,-1},{1,1}};
        for (int i = 0; i < rays.length; i++) {
            int dr = rays[i][0], df = rays[i][1];
            int r = row + dr, f = file + df;
            while (inside(r, f)) {
                char p = b[r][f];
                if (p != '.' && p != 0) {
                    boolean sameSide = by == Side.WHITE
                            ? Character.isUpperCase(p) : Character.isLowerCase(p);
                    if (sameSide) {
                        char type = Character.toLowerCase(p);
                        if (type == 'q' || (i < 4 && type == 'r')
                                || (i >= 4 && type == 'b')) return true;
                    }
                    break;
                }
                r += dr;
                f += df;
            }
        }
        return false;
    }

    static Side opposite(Side s) {
        return s == Side.WHITE ? Side.BLACK : Side.WHITE;
    }

    static boolean inside(int r, int f) { return r >= 0 && r < 8 && f >= 0 && f < 8; }
    private static boolean valid(char[][] b) {
        if (b == null || b.length != 8) return false;
        for (char[] row : b) if (row == null || row.length != 8) return false;
        return true;
    }
}
