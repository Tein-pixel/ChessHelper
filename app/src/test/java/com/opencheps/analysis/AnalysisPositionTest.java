package com.opencheps.analysis;

import org.junit.Test;
import static org.junit.Assert.*;

public class AnalysisPositionTest {
    @Test public void acceptsStartingFen() {
        assertTrue(AnalysisPosition.isValidFen(AnalysisPosition.START_FEN));
    }
    @Test public void rejectsWrongRankCount() {
        assertFalse(AnalysisPosition.isValidFen("8/8/8/8/8/8/8 w - - 0 1"));
    }
    @Test public void rejectsInvalidSideOrMissingKings() {
        assertFalse(AnalysisPosition.isValidFen("8/8/8/8/8/8/8/8 x - - 0 1"));
        assertFalse(AnalysisPosition.isValidFen("8/8/8/8/8/8/8/8 w - - 0 1"));
    }
    @Test public void formatsCoordinateMoves() {
        assertEquals("e2→e4", AnalysisPosition.formatUci("e2e4"));
        assertEquals("e7→e8=Q", AnalysisPosition.formatUci("e7e8q"));
    }
    @Test public void formatsVariationAndReplies() {
        assertEquals("1. e2→e4   e7→e5   2. g1→f3",
                AnalysisPosition.formatLine("e2e4 e7e5 g1f3", 6));
        assertTrue(AnalysisPosition.continuationHint("e2e4 e7e5 g1f3")
                .contains("Opponent reply: e7→e5"));
    }
    @Test public void convertsSideToMoveScoreToWhitePerspective() {
        assertEquals("White +0.42", AnalysisPosition.formatEvaluation(42, false, "w"));
        assertEquals("Black +0.42", AnalysisPosition.formatEvaluation(42, false, "b"));
        assertEquals("White +0.42", AnalysisPosition.formatEvaluation(-42, false, "b"));
    }
    @Test public void labelsMateWinnerCorrectly() {
        assertEquals("M3 · White mates", AnalysisPosition.formatEvaluation(99997, true, "w"));
        assertEquals("M3 · Black mates", AnalysisPosition.formatEvaluation(99997, true, "b"));
        assertEquals("M2 · White mates", AnalysisPosition.formatEvaluation(-99998, true, "b"));
    }
}
