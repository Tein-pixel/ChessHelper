package com.opencheps.vision;

import com.opencheps.util.Side;

import org.junit.Test;

import static org.junit.Assert.*;

public class ChessRulesTest {
    @Test public void standardStartingPositionIsValid() {
        char[][] board = startPosition();
        assertTrue(FenBuilder.validate(board).ok);
        assertTrue(PositionLegality.validate(board, Side.WHITE).ok);
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                FenBuilder.build(board, Side.WHITE, Side.WHITE, "KQkq", "-", 0, 1));
    }

    @Test public void nonMovingKingCannotBeInCheck() {
        char[][] board = emptyBoard();
        board[7][4] = 'K';
        board[0][4] = 'k';
        board[6][4] = 'R';
        assertTrue(PositionLegality.validate(board, Side.BLACK).ok);
        assertFalse(PositionLegality.validate(board, Side.WHITE).ok);
    }

    @Test public void e2e4IsRecognizedAsLegalQuietMove() {
        char[][] before = startPosition();
        char[][] after = copy(before);
        after[6][4] = '.';
        after[4][4] = 'P';
        MoveAnalyzer.Result result = MoveAnalyzer.analyze(before, after,
                Side.WHITE, "KQkq", "-");
        assertEquals(MoveAnalyzer.Kind.QUIET, result.kind);
        assertEquals(Side.WHITE, result.mover);
    }

    @Test public void pawnCannotTeleportAcrossTheBoard() {
        char[][] before = startPosition();
        char[][] after = copy(before);
        after[6][4] = '.';
        after[3][4] = 'P';
        MoveAnalyzer.Result result = MoveAnalyzer.analyze(before, after,
                Side.WHITE, "KQkq", "-");
        assertEquals(MoveAnalyzer.Kind.UNKNOWN, result.kind);
    }

    @Test public void knightUsesLShapedMovement() {
        char[][] before = startPosition();
        char[][] after = copy(before);
        after[7][1] = '.';
        after[5][2] = 'N';
        MoveAnalyzer.Result result = MoveAnalyzer.analyze(before, after,
                Side.WHITE, "KQkq", "-");
        assertEquals(MoveAnalyzer.Kind.QUIET, result.kind);
    }

    @Test public void enPassantRequiresTheRecordedTargetSquare() {
        char[][] before = emptyBoard();
        before[7][7] = 'K';
        before[0][0] = 'k';
        before[3][4] = 'P'; // e5
        before[3][3] = 'p'; // d5

        char[][] after = copy(before);
        after[3][4] = '.';
        after[3][3] = '.';
        after[2][3] = 'P'; // d6

        assertEquals(MoveAnalyzer.Kind.EN_PASSANT,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "-", "d6").kind);
        assertEquals(MoveAnalyzer.Kind.UNKNOWN,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "-", "-").kind);
    }

    @Test public void castlingRequiresRightAndCorrectRookMotion() {
        char[][] before = emptyBoard();
        before[7][4] = 'K';
        before[7][7] = 'R';
        before[0][0] = 'k';

        char[][] after = copy(before);
        after[7][4] = '.';
        after[7][7] = '.';
        after[7][6] = 'K';
        after[7][5] = 'R';

        assertEquals(MoveAnalyzer.Kind.CASTLE,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "K", "-").kind);
        assertEquals(MoveAnalyzer.Kind.UNKNOWN,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "-", "-").kind);
    }

    @Test public void promotionMustBecomeAValidPromotionPiece() {
        char[][] before = emptyBoard();
        before[7][7] = 'K';
        before[0][7] = 'k';
        before[1][0] = 'P';
        char[][] after = copy(before);
        after[1][0] = '.';
        after[0][0] = 'Q';

        assertEquals(MoveAnalyzer.Kind.PROMOTION,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "-", "-").kind);
    }

    @Test public void rookCannotJumpOverItsOwnPawn() {
        char[][] before = startPosition();
        char[][] after = copy(before);
        after[7][0] = '.';
        after[5][0] = 'R';
        assertEquals(MoveAnalyzer.Kind.UNKNOWN,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "KQkq", "-").kind);
    }

    @Test public void kingCannotMoveIntoAnAttackedSquare() {
        char[][] before = emptyBoard();
        before[7][4] = 'K';
        before[0][0] = 'k';
        before[0][4] = 'r';
        char[][] after = copy(before);
        after[7][4] = '.';
        after[6][4] = 'K';
        assertEquals(MoveAnalyzer.Kind.UNKNOWN,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "-", "-").kind);
    }

    @Test public void enPassantCannotExposeOwnKingToRook() {
        char[][] before = emptyBoard();
        before[3][0] = 'K'; // a5
        before[0][0] = 'k'; // a8
        before[3][5] = 'P'; // f5
        before[3][6] = 'p'; // g5, captured pawn
        before[3][7] = 'r'; // h5, rook behind both pawns

        char[][] after = copy(before);
        after[3][5] = '.';
        after[3][6] = '.';
        after[2][6] = 'P'; // g6

        assertEquals(MoveAnalyzer.Kind.UNKNOWN,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "-", "g6").kind);
    }

    @Test public void blackBottomPerspectiveMapsBlackPawnMove() {
        char[][] standardBefore = startPosition();
        char[][] standardAfter = copy(standardBefore);
        standardAfter[1][4] = '.';
        standardAfter[3][4] = 'p';

        char[][] displayedBefore = FenBuilder.flip(standardBefore);
        char[][] displayedAfter = FenBuilder.flip(standardAfter);
        MoveAnalyzer.Result result = MoveAnalyzer.analyze(
                displayedBefore, displayedAfter, Side.BLACK, "KQkq", "-");
        assertEquals(MoveAnalyzer.Kind.QUIET, result.kind);
        assertEquals(Side.BLACK, result.mover);
    }

    @Test public void castlingThroughAnAttackedSquareIsRejected() {
        char[][] before = emptyBoard();
        before[7][4] = 'K';
        before[7][7] = 'R';
        before[0][0] = 'k';
        before[0][5] = 'r'; // attacks f1, the king's transit square

        char[][] after = copy(before);
        after[7][4] = '.';
        after[7][7] = '.';
        after[7][6] = 'K';
        after[7][5] = 'R';
        assertEquals(MoveAnalyzer.Kind.UNKNOWN,
                MoveAnalyzer.analyze(before, after, Side.WHITE, "K", "-").kind);
    }

    @Test public void whiteDoublePawnPushRecordsEnPassantTarget() {
        char[][] before = startPosition();
        char[][] after = copy(before);
        after[6][4] = '.';
        after[4][4] = 'P';
        FenMetadataTracker tracker = new FenMetadataTracker();
        tracker.resetToInitialPosition();
        tracker.recordMove(before, after, Side.WHITE, Side.WHITE, MoveAnalyzer.Kind.QUIET);
        assertEquals("e3", tracker.enPassantTarget());
        assertEquals("KQkq", tracker.castlingRights());
        assertEquals(0, tracker.halfmoveClock());
        assertEquals(1, tracker.fullmoveNumber());
    }

    @Test public void kingMoveClearsBothCastlingRightsForThatSide() {
        char[][] before = emptyBoard();
        before[7][4] = 'K';
        before[7][0] = 'R';
        before[7][7] = 'R';
        before[0][4] = 'k';
        char[][] after = copy(before);
        after[7][4] = '.';
        after[6][4] = 'K';

        FenMetadataTracker tracker = new FenMetadataTracker();
        tracker.resetToInitialPosition();
        tracker.recordMove(before, after, Side.WHITE, Side.WHITE, MoveAnalyzer.Kind.QUIET);
        assertEquals("kq", tracker.castlingRights());
        assertEquals(1, tracker.halfmoveClock());
    }

    @Test public void rookLeavingHomeSquareClearsOnlyItsCastleSide() {
        char[][] before = emptyBoard();
        before[7][4] = 'K';
        before[7][0] = 'R';
        before[7][7] = 'R';
        before[0][4] = 'k';
        char[][] after = copy(before);
        after[7][7] = '.';
        after[6][7] = 'R';

        FenMetadataTracker tracker = new FenMetadataTracker();
        tracker.resetToInitialPosition();
        tracker.recordMove(before, after, Side.WHITE, Side.WHITE, MoveAnalyzer.Kind.QUIET);
        assertEquals("Qkq", tracker.castlingRights());
    }

    @Test public void capturingHomeRookClearsItsCastlingRight() {
        char[][] before = emptyBoard();
        before[7][4] = 'K';
        before[7][7] = 'R';
        before[0][4] = 'k';
        before[0][7] = 'r';
        char[][] after = copy(before);
        after[0][7] = '.';
        after[7][7] = 'r';

        FenMetadataTracker tracker = new FenMetadataTracker();
        tracker.resetToInitialPosition();
        tracker.recordMove(before, after, Side.WHITE, Side.BLACK, MoveAnalyzer.Kind.CAPTURE);
        assertEquals("Qq", tracker.castlingRights());
        assertEquals(2, tracker.fullmoveNumber());
    }

    private static char[][] startPosition() {
        return new char[][]{
                {'r','n','b','q','k','b','n','r'},
                {'p','p','p','p','p','p','p','p'},
                {'.','.','.','.','.','.','.','.'},
                {'.','.','.','.','.','.','.','.'},
                {'.','.','.','.','.','.','.','.'},
                {'.','.','.','.','.','.','.','.'},
                {'P','P','P','P','P','P','P','P'},
                {'R','N','B','Q','K','B','N','R'}
        };
    }

    private static char[][] emptyBoard() {
        char[][] board = new char[8][8];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) board[r][f] = '.';
        }
        return board;
    }

    private static char[][] copy(char[][] source) {
        char[][] result = new char[8][8];
        for (int r = 0; r < 8; r++) result[r] = source[r].clone();
        return result;
    }
}
