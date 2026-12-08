package com.opencheps.vision;

import android.graphics.Bitmap;
import android.util.Log;

import com.opencheps.util.Side;

public class PieceClassifier {

    private static final String TAG = "OC/Classifier";

    private static final char[] START_WHITE_POV = {
        'r','n','b','q','k','b','n','r',
        'p','p','p','p','p','p','p','p',
        '.','.','.','.','.','.','.','.',
        '.','.','.','.','.','.','.','.',
        '.','.','.','.','.','.','.','.',
        '.','.','.','.','.','.','.','.',
        'P','P','P','P','P','P','P','P',
        'R','N','B','Q','K','B','N','R'
    };

    private SquareSampler.Sample[] templates;
    private SquareSampler.Sample[] previousFrame;
    private char[] previousLabels;
    private char[] labels;
    private float emptyEdgeMax;
    private float occupiedEdgeMin;
    private float pieceColorThreshold;
    private float frameChangeThreshold;
    private boolean trained;
    private Side bootstrapSide;

    public boolean isTrained() { return trained; }
    public Side bootstrapSide() { return bootstrapSide; }

    public synchronized boolean tryBootstrap(Bitmap bmp, BoardDetector.Board board) {
        return tryBootstrap(bmp, board, Side.WHITE);
    }

    /** The selected playing side is the board's bottom side; do not infer it from theme brightness. */
    public synchronized boolean tryBootstrap(Bitmap bmp, BoardDetector.Board board,
                                              Side expectedBottomSide) {
        if (board == null || expectedBottomSide == null) return false;
        SquareSampler.Sample[] samples = sampleAll(bmp, board);
        if (samples == null) return false;

        float maxEmptyEdge = 0;
        int emptyCount = 0;
        for (int r = 2; r <= 5; r++) for (int f = 0; f < 8; f++) {
            float e = samples[r * 8 + f].edgeEnergy;
            if (e > maxEmptyEdge) maxEmptyEdge = e;
            emptyCount++;
        }

        float minOccupiedEdge = Float.MAX_VALUE;
        int occCount = 0;
        for (int r = 0; r < 8; r++) {
            if (r >= 2 && r <= 5) continue;
            for (int f = 0; f < 8; f++) {
                float e = samples[r * 8 + f].edgeEnergy;
                if (e < minOccupiedEdge) minOccupiedEdge = e;
                occCount++;
            }
        }

        if (minOccupiedEdge < maxEmptyEdge * 1.5f) {
            Log.i(TAG, "bootstrap reject: minOccupied=" + minOccupiedEdge
                    + " maxEmpty=" + maxEmptyEdge);
            return false;
        }

        emptyEdgeMax = maxEmptyEdge;
        occupiedEdgeMin = minOccupiedEdge;
        pieceColorThreshold = (maxEmptyEdge + minOccupiedEdge) * 0.5f;

        // Board orientation is taken from the user's explicit side selection.
        // Theme-dependent luminance is not a reliable way to infer piece colour.
        Side side = expectedBottomSide;

        char[] map = side == Side.WHITE ? START_WHITE_POV : flipLabels(START_WHITE_POV);
        templates = samples;
        labels = map;
        bootstrapSide = side;

        previousFrame = samples;
        previousLabels = new char[64];
        for (int i = 0; i < 64; i++) previousLabels[i] = labels[i];

        float maxBootstrapNoise = 0;
        for (int i = 0; i < 64; i++) {
            if (labels[i] != '.') continue;
            for (int j = i + 1; j < 64; j++) {
                if (labels[j] != '.') continue;
                if ((((i/8)+(i%8))&1) != (((j/8)+(j%8))&1)) continue;
                float d = SquareSampler.lumDistance(samples[i].feature, samples[j].feature);
                if (d > maxBootstrapNoise) maxBootstrapNoise = d;
            }
        }
        frameChangeThreshold = Math.max(0.3f, maxBootstrapNoise * 2.0f + 0.1f);

        trained = true;
        Log.i(TAG, "BOOTSTRAPPED side=" + side
                + " emptyMax=" + maxEmptyEdge
                + " occMin=" + minOccupiedEdge
                + " thr=" + pieceColorThreshold
                + " frameChangeThr=" + frameChangeThreshold);
        return true;
    }

    public synchronized char[][] classifyBoard(Bitmap bmp, BoardDetector.Board board) {
        if (!trained) return null;
        SquareSampler.Sample[] samples = sampleAll(bmp, board);
        if (samples == null) return null;

        char[][] grid = new char[8][8];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                int idx = r * 8 + f;
                if (previousFrame != null && previousLabels != null) {
                    float fd = SquareSampler.lumDistance(
                            samples[idx].feature, previousFrame[idx].feature);
                    if (fd < frameChangeThreshold) {
                        grid[r][f] = previousLabels[idx];
                        continue;
                    }
                }
                char detected = classifyOne(samples[idx], r, f);
                if (detected == 0) return null;
                grid[r][f] = detected;
            }
        }
        return grid;
    }

    public synchronized void commitConfirmed(char[][] grid, Bitmap bmp, BoardDetector.Board board) {
        if (!trained || grid == null) return;
        SquareSampler.Sample[] samples = sampleAll(bmp, board);
        if (samples == null) return;
        previousFrame = samples;
        if (previousLabels == null) previousLabels = new char[64];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                previousLabels[r * 8 + f] = grid[r][f] == 0 ? '.' : grid[r][f];
            }
        }
    }

    private SquareSampler.Sample[] sampleAll(Bitmap bmp, BoardDetector.Board board) {
        if (board.square < 8) return null;
        int rad = Math.max(4, (int) (board.square * 0.32f));
        SquareSampler.Sample[] samples = new SquareSampler.Sample[64];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                int cx = Math.round(board.left + (f + 0.5f) * board.square);
                int cy = Math.round(board.top  + (r + 0.5f) * board.square);
                samples[r * 8 + f] = SquareSampler.sample(bmp, cx, cy, rad);
            }
        }
        return samples;
    }

    private char[] flipLabels(char[] src) {
        char[] o = new char[64];
        for (int r = 0; r < 8; r++)
            for (int f = 0; f < 8; f++)
                o[r * 8 + f] = src[(7 - r) * 8 + (7 - f)];
        return o;
    }

    private char classifyOne(SquareSampler.Sample sample, int row, int file) {
        if (sample.edgeEnergy < pieceColorThreshold) return '.';

        boolean lightSquare = ((row + file) & 1) == 0;
        char[] pieceClasses = {'P','p','N','n','B','b','R','r','Q','q','K','k'};
        float[] bestByClass = new float[pieceClasses.length];
        java.util.Arrays.fill(bestByClass, Float.MAX_VALUE);

        // Compare both colours and rank candidate piece classes, not individual
        // duplicate templates. This avoids brightness assumptions and lets the
        // scanner abstain when two distinct piece classes look nearly identical.
        for (int i = 0; i < templates.length; i++) {
            char templatePiece = labels[i];
            if (templatePiece == '.') continue;
            boolean templateLight = (((i / 8) + (i % 8)) & 1) == 0;
            if (templateLight != lightSquare) continue;

            int classIndex = classIndex(templatePiece, pieceClasses);
            if (classIndex < 0) continue;
            float distance = SquareSampler.lumDistance(
                    sample.feature, templates[i].feature);
            if (distance < bestByClass[classIndex]) {
                bestByClass[classIndex] = distance;
            }
        }

        int bestIndex = -1;
        float best = Float.MAX_VALUE;
        float second = Float.MAX_VALUE;
        for (int i = 0; i < bestByClass.length; i++) {
            float value = bestByClass[i];
            if (value < best) {
                second = best;
                best = value;
                bestIndex = i;
            } else if (value < second) {
                second = value;
            }
        }
        if (bestIndex < 0) return 0;

        // Ambiguous shape/colour matches are not silently converted to a pawn.
        // A small relative margin is deliberately conservative on unfamiliar themes.
        float requiredMargin = Math.max(1.0f, best * 0.06f);
        if (second < Float.MAX_VALUE && second - best <= requiredMargin) return 0;
        return pieceClasses[bestIndex];
    }

    private int classIndex(char piece, char[] classes) {
        for (int i = 0; i < classes.length; i++) {
            if (classes[i] == piece) return i;
        }
        return -1;
    }

    public synchronized void reset() {
        templates = null;
        labels = null;
        previousFrame = null;
        previousLabels = null;
        trained = false;
        bootstrapSide = null;
    }
}
