package com.opencheps.vision;

import com.opencheps.util.Side;

import java.util.ArrayList;
import java.util.List;

/** Conservative move-difference classifier with orthodox movement geometry. */
public class MoveAnalyzer {
    public enum Kind { NONE, QUIET, CAPTURE, CASTLE, EN_PASSANT, PROMOTION, UNKNOWN }

    public static class Result {
        public final Kind kind;
        public final Side mover;
        public final int changeCount;
        public Result(Kind kind, Side mover, int changeCount) {
            this.kind = kind; this.mover = mover; this.changeCount = changeCount;
        }
    }

    public static Result analyze(char[][] prev, char[][] curr) {
        return analyze(prev, curr, Side.WHITE, "-", "-");
    }

    public static Result analyze(char[][] prev, char[][] curr, Side bottomSide,
                                  String castlingRights, String enPassantTarget) {
        if (!valid(prev) || !valid(curr) || bottomSide == null) return unknown(0);
        char[][] before = bottomSide == Side.BLACK ? FenBuilder.flip(prev) : copy(prev);
        char[][] after = bottomSide == Side.BLACK ? FenBuilder.flip(curr) : copy(curr);

        List<Change> empty = new ArrayList<>(), fill = new ArrayList<>(), replace = new ArrayList<>();
        int count = 0;
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) {
            char a = norm(before[r][f]), b = norm(after[r][f]);
            if (a == b) continue;
            count++;
            Change c = new Change(r, f, a, b);
            if (a != '.' && b == '.') empty.add(c);
            else if (a == '.' && b != '.') fill.add(c);
            else replace.add(c);
        }
        if (count == 0) return new Result(Kind.NONE, null, 0);

        if (empty.size() == 1 && fill.size() == 1 && replace.isEmpty()) {
            Change from = empty.get(0), to = fill.get(0);
            Side mover = side(from.oldPiece);
            boolean promotion = isPromotion(from.oldPiece, to.newPiece, to.row);
            if (mover == null || side(to.newPiece) != mover
                    || (!promotion && type(from.oldPiece) != type(to.newPiece))
                    || !ordinary(before, after, from, to, mover, false)) return unknown(count);
            return new Result(promotion ? Kind.PROMOTION : Kind.QUIET, mover, count);
        }

        if (empty.size() == 1 && fill.isEmpty() && replace.size() == 1) {
            Change from = empty.get(0), to = replace.get(0);
            Side mover = side(from.oldPiece);
            boolean promotion = isPromotion(from.oldPiece, to.newPiece, to.row);
            if (mover == null || side(to.oldPiece) == mover || side(to.newPiece) != mover
                    || (!promotion && type(from.oldPiece) != type(to.newPiece))
                    || !ordinary(before, after, from, to, mover, true)) return unknown(count);
            return new Result(promotion ? Kind.PROMOTION : Kind.CAPTURE, mover, count);
        }

        if (empty.size() == 2 && fill.size() == 1 && replace.isEmpty()) {
            Change from = null, victim = null, to = fill.get(0);
            for (Change c : empty) {
                if (type(c.oldPiece) != 'p') return unknown(count);
                if (side(c.oldPiece) == side(to.newPiece)) from = c;
                else victim = c;
            }
            if (from == null || victim == null || type(to.newPiece) != 'p') return unknown(count);
            Side mover = side(from.oldPiece);
            int dir = mover == Side.WHITE ? -1 : 1;
            if (side(victim.oldPiece) == mover || side(to.newPiece) != mover
                    || to.row != from.row + dir || Math.abs(to.file - from.file) != 1
                    || victim.row != from.row || victim.file != to.file
                    || norm(before[to.row][to.file]) != '.'
                    || enPassantTarget == null || !squareName(to.row, to.file).equals(enPassantTarget)
                    || PositionLegality.isKingInCheck(after, mover)) return unknown(count);
            return new Result(Kind.EN_PASSANT, mover, count);
        }

        if (empty.size() == 2 && fill.size() == 2 && replace.isEmpty()) {
            Result castle = castle(before, after, empty, fill, count, castlingRights);
            return castle == null ? unknown(count) : castle;
        }
        return unknown(count);
    }

    private static boolean ordinary(char[][] before, char[][] after, Change from,
                                    Change to, Side mover, boolean capture) {
        int dr = to.row - from.row, df = to.file - from.file;
        int ar = Math.abs(dr), af = Math.abs(df);
        char p = type(from.oldPiece);
        boolean validMove;
        switch (p) {
            case 'p':
                int dir = mover == Side.WHITE ? -1 : 1;
                if (capture) validMove = dr == dir && af == 1;
                else {
                    validMove = df == 0 && dr == dir && norm(before[to.row][to.file]) == '.';
                    if (!validMove && df == 0 && dr == 2 * dir
                            && from.row == (mover == Side.WHITE ? 6 : 1)
                            && norm(before[from.row + dir][from.file]) == '.'
                            && norm(before[to.row][to.file]) == '.') validMove = true;
                }
                break;
            case 'n': validMove = (ar == 2 && af == 1) || (ar == 1 && af == 2); break;
            case 'b': validMove = ar == af && ar > 0 && clearPath(before, from, to); break;
            case 'r': validMove = ((dr == 0) != (df == 0)) && clearPath(before, from, to); break;
            case 'q': validMove = ((ar == af && ar > 0) || ((dr == 0) != (df == 0)))
                    && clearPath(before, from, to); break;
            case 'k': validMove = Math.max(ar, af) == 1; break;
            default: validMove = false;
        }
        return validMove && !PositionLegality.isKingInCheck(after, mover);
    }

    private static Result castle(char[][] before, char[][] after, List<Change> empty,
                                 List<Change> fill, int count, String rights) {
        Change kFrom = null, rFrom = null, kTo = null, rTo = null;
        for (Change c : empty) {
            if (type(c.oldPiece) == 'k') kFrom = c;
            else if (type(c.oldPiece) == 'r') rFrom = c;
            else return null;
        }
        for (Change c : fill) {
            if (type(c.newPiece) == 'k') kTo = c;
            else if (type(c.newPiece) == 'r') rTo = c;
            else return null;
        }
        if (kFrom == null || rFrom == null || kTo == null || rTo == null) return null;
        Side mover = side(kFrom.oldPiece);
        if (mover == null || side(rFrom.oldPiece) != mover
                || side(kTo.newPiece) != mover || side(rTo.newPiece) != mover) return null;
        int row = mover == Side.WHITE ? 7 : 0;
        boolean kingSide = kTo.file == 6;
        int rookFrom = kingSide ? 7 : 0, rookTo = kingSide ? 5 : 3;
        int kingTo = kingSide ? 6 : 2;
        char right = mover == Side.WHITE ? (kingSide ? 'K' : 'Q') : (kingSide ? 'k' : 'q');
        if (kFrom.row != row || kFrom.file != 4 || kTo.row != row || kTo.file != kingTo
                || rFrom.row != row || rFrom.file != rookFrom
                || rTo.row != row || rTo.file != rookTo
                || rights == null || rights.indexOf(right) < 0) return null;
        int step = kingSide ? 1 : -1;
        for (int f = 4 + step; f != rookFrom; f += step) {
            if (norm(before[row][f]) != '.') return null;
        }
        Side enemy = PositionLegality.opposite(mover);
        if (PositionLegality.isSquareAttacked(before, row, 4, enemy)) return null;
        char[][] through = copy(before);
        through[row][4] = '.';
        through[row][4 + step] = kFrom.oldPiece;
        if (PositionLegality.isSquareAttacked(through, row, 4 + step, enemy)
                || PositionLegality.isKingInCheck(after, mover)) return null;
        return new Result(Kind.CASTLE, mover, count);
    }

    private static boolean clearPath(char[][] b, Change from, Change to) {
        int dr = Integer.compare(to.row, from.row), df = Integer.compare(to.file, from.file);
        int r = from.row + dr, f = from.file + df;
        while (r != to.row || f != to.file) {
            if (norm(b[r][f]) != '.') return false;
            r += dr; f += df;
        }
        return true;
    }

    private static boolean isPromotion(char from, char to, int row) {
        if (type(from) != 'p' || (row != 0 && row != 7)) return false;
        char t = type(to);
        return t == 'q' || t == 'r' || t == 'b' || t == 'n';
    }

    private static String squareName(int row, int file) {
        return "" + (char) ('a' + file) + (8 - row);
    }
    private static char type(char p) { return Character.toLowerCase(p); }
    private static char norm(char p) { return p == 0 ? '.' : p; }
    private static Side side(char p) {
        if (p == '.' || p == 0) return null;
        return Character.isUpperCase(p) ? Side.WHITE : Side.BLACK;
    }
    private static boolean valid(char[][] b) {
        if (b == null || b.length != 8) return false;
        for (char[] row : b) if (row == null || row.length != 8) return false;
        return true;
    }
    private static char[][] copy(char[][] b) {
        char[][] result = new char[8][8];
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) result[r][f] = norm(b[r][f]);
        return result;
    }
    private static Result unknown(int n) { return new Result(Kind.UNKNOWN, null, n); }

    private static final class Change {
        final int row, file;
        final char oldPiece, newPiece;
        Change(int row, int file, char oldPiece, char newPiece) {
            this.row = row; this.file = file; this.oldPiece = oldPiece; this.newPiece = newPiece;
        }
    }
}
