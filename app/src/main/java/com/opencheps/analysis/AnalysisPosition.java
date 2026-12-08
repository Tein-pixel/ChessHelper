package com.opencheps.analysis;

import com.opencheps.engine.StockfishEngine;
import java.util.Locale;

/** FEN and UCI presentation helpers shared by the offline analysis screen. */
public final class AnalysisPosition {
    public static final String START_FEN =
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    private AnalysisPosition() {}

    public static boolean isValidFen(String fen) {
        if (fen == null) return false;
        String[] fields = fen.trim().split("\\s+");
        if (fields.length != 6 || !("w".equals(fields[1]) || "b".equals(fields[1]))) return false;
        String[] ranks = fields[0].split("/", -1);
        if (ranks.length != 8) return false;
        int whiteKings = 0;
        int blackKings = 0;
        for (String rank : ranks) {
            int squares = 0;
            for (int i = 0; i < rank.length(); i++) {
                char value = rank.charAt(i);
                if (value >= '1' && value <= '8') squares += value - '0';
                else if ("prnbqkPRNBQK".indexOf(value) >= 0) {
                    squares++;
                    if (value == 'K') whiteKings++;
                    if (value == 'k') blackKings++;
                } else return false;
            }
            if (squares != 8) return false;
        }
        if (whiteKings != 1 || blackKings != 1) return false;
        if (!"-".equals(fields[2])) {
            for (int i = 0; i < fields[2].length(); i++) {
                if ("KQkq".indexOf(fields[2].charAt(i)) < 0) return false;
            }
        }
        if (!"-".equals(fields[3]) && !fields[3].matches("[a-h][36]")) return false;
        try {
            if (Integer.parseInt(fields[4]) < 0 || Integer.parseInt(fields[5]) < 1) return false;
        } catch (NumberFormatException e) {
            return false;
        }
        return true;
    }

    public static String formatUci(String uci) {
        if (uci == null || !uci.matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) return "—";
        return uci.substring(0, 2) + "→" + uci.substring(2, 4)
                + (uci.length() > 4 ? "=" + Character.toUpperCase(uci.charAt(4)) : "");
    }

    public static String formatLine(String line, int maxPlies) {
        if (line == null || line.trim().isEmpty()) return "No continuation available";
        String[] moves = line.trim().split("\\s+");
        StringBuilder result = new StringBuilder();
        int count = Math.min(moves.length, Math.max(1, maxPlies));
        for (int i = 0; i < count; i++) {
            if (!moves[i].matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) break;
            if (result.length() > 0) result.append("   ");
            if ((i & 1) == 0) result.append((i / 2) + 1).append(". ");
            result.append(formatUci(moves[i]));
        }
        return result.length() == 0 ? "No continuation available" : result.toString();
    }

    /** UCI cp/mate scores are relative to the side to move in the searched FEN. */
    public static String formatEvaluation(int cp, boolean mate, String sideToMove) {
        boolean whiteToMove = !"b".equals(sideToMove);
        if (mate) {
            int distance = Math.abs(100000 - Math.abs(cp));
            boolean matingSideIsWhite = (cp >= 0) == whiteToMove;
            return "M" + distance + " · " + (matingSideIsWhite ? "White mates" : "Black mates");
        }
        int whiteCp = whiteToMove ? cp : -cp;
        if (Math.abs(whiteCp) < 12) return "≈ Equal";
        return String.format(Locale.ROOT, "%s +%.2f",
                whiteCp > 0 ? "White" : "Black", Math.abs(whiteCp) / 100.0);
    }

    public static String continuationHint(String line) {
        if (line == null) return "The engine did not return a continuation.";
        String[] moves = line.trim().split("\\s+");
        if (moves.length < 2 || !moves[1].matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) {
            return "No opponent reply was included in this line.";
        }
        StringBuilder hint = new StringBuilder("Opponent reply: ").append(formatUci(moves[1]));
        if (moves.length > 2 && moves[2].matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) {
            hint.append("   ·   Follow-up: ").append(formatUci(moves[2]));
        }
        if (moves.length > 3 && moves[3].matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) {
            hint.append("   ·   Next reply: ").append(formatUci(moves[3]));
        }
        return hint.toString();
    }

    public static String tacticalHint(String fen, StockfishEngine.Pv pv, String sideToMove) {
        if (pv == null) return "Run an analysis to inspect the position.";
        if (pv.mate) return "Forced mating sequence found: "
                + formatEvaluation(pv.cp, true, sideToMove) + ".";
        String uci = pv.uci;
        if (uci != null && uci.length() >= 4) {
            if (uci.length() > 4) {
                return "Promotion move: the pawn can promote to "
                        + Character.toUpperCase(uci.charAt(4)) + ".";
            }
            char target = pieceAt(fen, uci.substring(2, 4));
            if (target != '.' && target != 0 && isOpponentPiece(target, sideToMove)) {
                return "Capture in the engine's top line: " + formatUci(uci)
                        + " takes a " + pieceName(target) + ".";
            }
            String[] fields = fen.trim().split("\\s+");
            if (fields.length >= 4 && fields[3].equals(uci.substring(2, 4))) {
                return "En-passant capture is available in the selected line.";
            }
        }
        if (Math.abs(pv.cp) >= 300) {
            String side = pv.cp > 0 ? sideToMove : ("b".equals(sideToMove) ? "w" : "b");
            return "The engine sees a clear advantage for "
                    + ("b".equals(side) ? "Black" : "White")
                    + ". Review the opponent reply before choosing a plan.";
        }
        return "No forced mate or direct capture was identified in this top line. "
                + "Use the opponent reply and follow-up below to study the plan.";
    }

    private static char pieceAt(String fen, String square) {
        String[] fields = fen.trim().split("\\s+");
        if (fields.length == 0) return 0;
        String[] ranks = fields[0].split("/");
        int file = square.charAt(0) - 'a';
        int rank = 8 - (square.charAt(1) - '0');
        if (rank < 0 || rank > 7 || file < 0 || file > 7) return 0;
        int currentFile = 0;
        for (int i = 0; i < ranks[rank].length(); i++) {
            char token = ranks[rank].charAt(i);
            if (token >= '1' && token <= '8') currentFile += token - '0';
            else {
                if (currentFile == file) return token;
                currentFile++;
            }
        }
        return 0;
    }

    private static boolean isOpponentPiece(char piece, String sideToMove) {
        boolean whitePiece = Character.isUpperCase(piece);
        return "b".equals(sideToMove) ? whitePiece : !whitePiece;
    }

    private static String pieceName(char piece) {
        switch (Character.toLowerCase(piece)) {
            case 'p': return "pawn";
            case 'n': return "knight";
            case 'b': return "bishop";
            case 'r': return "rook";
            case 'q': return "queen";
            case 'k': return "king";
            default: return "piece";
        }
    }
}
