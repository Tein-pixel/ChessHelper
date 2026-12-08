package com.opencheps.capture;

import com.opencheps.ai.VisionFallbackClient;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.opencheps.R;
import com.opencheps.engine.StockfishEngine;
import com.opencheps.overlay.ArrowOverlayView;
import com.opencheps.overlay.FloatingPanel;
import com.opencheps.overlay.OverlayService;
import com.opencheps.util.Prefs;
import com.opencheps.util.ChessUiState;
import com.opencheps.util.Side;
import com.opencheps.vision.BoardDetector;
import com.opencheps.vision.FenBuilder;
import com.opencheps.vision.FenMetadataTracker;
import com.opencheps.vision.MoveAnalyzer;
import com.opencheps.vision.PieceClassifier;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ScreenCaptureService extends Service {

    private static final String TAG = "OC/Capture";
    private static final String CHANNEL_ID = "opencheps_capture";

    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_USER_SIDE   = "user_side";
    public static final String ACTION_STOP       = "com.opencheps.STOP";

    private static final int[] ARROW_COLORS = {
            0xF4A8F0C3, 0xE86CCBFF, 0xE9FFD27A
    };
    private static final long    SAMPLE_PERIOD_MS = 500;
    private static final int     LOST_BOARD_THRESHOLD = 8;

    private MediaProjection projection;
    private VirtualDisplay   virtualDisplay;
    private ImageReader      reader;
    private HandlerThread    workerThread;
    private Handler          worker;

    private StockfishEngine  engine;
    private boolean engineReady;
    private PieceClassifier classifier;
    private VisionFallbackClient visionFallback;
    private boolean remoteVisionMode=false;
    private Side remoteBottomSide=Side.WHITE;
    private String visionCandidateHash="", remoteBoardHash="";
    private int visionStableFrames=0;

    private int captureW, captureH, density;
    private int screenW, screenH;
    private float capToScreenX = 1f, capToScreenY = 1f;
    private volatile boolean busy = false;
    private volatile boolean paused = true;

    private Side userSide = Side.WHITE;

    private char[][] confirmedGrid;
    private char[][] candidateGrid;
    private int candidateRepeats;
    private Side observedStm = Side.WHITE;
    private String lastEngineFen = "";
    private String lastFailedEngineFen = "";
    private long retryFailedEngineAt = 0L;
    private String lastDisplayedArrowFen = "";
    private final FenMetadataTracker fenMetadata = new FenMetadataTracker();
    private int lostBoardCount = 0;
    private BoardDetector.Board lastKnownBoard;
    private List<ArrowOverlayView.Arrow> currentArrows = new ArrayList<>();
    private List<StockfishEngine.Pv> currentPvs = new ArrayList<>();

    @Nullable @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startInForeground();

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        String sideStr = intent.getStringExtra(EXTRA_USER_SIDE);
        if (sideStr == null) sideStr = Prefs.userSide(this);
        userSide = "b".equals(sideStr) ? Side.BLACK : Side.WHITE;

        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(resultCode, data);
        if (projection == null) {
            Log.e(TAG, "MediaProjection acquisition failed");
            stopSelf();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }
        }, null);

        workerThread = new HandlerThread("oc-worker", Thread.NORM_PRIORITY);
        workerThread.start();
        worker = new Handler(workerThread.getLooper());

        engine = new StockfishEngine();
        classifier = new PieceClassifier();
        visionFallback = new VisionFallbackClient(getApplicationContext());

        worker.post(() -> {
            try {
                engine.start(getApplicationContext());
                engineReady = true;
                panelStatus("Engine ready · playing as " + userSide);
            } catch (Exception e) {
                Log.e(TAG, "engine start failed", e);
                panelStatus("Engine error: " + e.getMessage());
            }
        });

        setupVirtualDisplay();
        wirePanel();
        worker.postDelayed(sampleLoop, 1000);
        panelStatus("Connected · tap Play to scan");
        return START_STICKY;
    }

    private void wirePanel() {
        new Handler(getMainLooper()).postDelayed(() -> {
            FloatingPanel p = OverlayService.panel();
            if (p != null) {
                p.placeBottomLeft(screenW, screenH);
                p.setUserSide(userSide);
                p.setPaused(true);
                p.setStatus("Ready · tap play to scan");
                p.setListener(new FloatingPanel.Listener() {
                    @Override public void onPauseToggle(boolean isPaused) {
                        paused = isPaused;
                        if (isPaused) {
                            OverlayService.clearAll();
                            panelStatus("Paused");
                        } else {
                            lastEngineFen = "";
                            lastDisplayedArrowFen = "";
                            candidateGrid = null;
                            candidateRepeats = 0;
                            if (worker != null) worker.post(() -> drainReader());
                            panelStatus("Resumed");
                        }
                    }
                    @Override public void onStop() { stopSelf(); }
                    @Override public void onRecalibrate() {
                        classifier.reset();
                        resetGameState();
                        OverlayService.clearAll();
                        panelStatus("Recalibrating · show starting position");
                    }
                    @Override public void onSideChange(Side newSide) {
                        userSide = newSide;
                        Prefs.setUserSide(getApplicationContext(),
                                newSide == Side.BLACK ? "b" : "w");
                        if (classifier.isTrained() && classifier.bootstrapSide() != newSide) {
                            classifier.reset();
                            resetGameState();
                            OverlayService.clearAll();
                            panelStatus("Switched to " + newSide + " · recalibrate");
                        } else {
                            lastEngineFen = "";
                            lastDisplayedArrowFen = "";
                            Side freshTurn = ChessUiState.getTurnSide(getApplicationContext());
                            if (freshTurn != null) observedStm = freshTurn;
                            currentPvs.clear();
                            currentArrows.clear();
                            OverlayService.clearArrowsOnly();
                            panelEval("");
                            panelStatus(observedStm == null
                                    ? "Turn unknown · waiting for status"
                                    : "Now playing " + newSide);
                        }
                    }
                });
            }
        }, 400);
    }

    private void resetGameState() {
        confirmedGrid = null;
        candidateGrid = null;
        remoteVisionMode = false;
        remoteBottomSide = Side.WHITE;
        visionCandidateHash = "";
        remoteBoardHash = "";
        visionStableFrames = 0;
        candidateRepeats = 0;
        lastEngineFen = "";
        lastFailedEngineFen = "";
        retryFailedEngineAt = 0L;
        lastDisplayedArrowFen = "";
        observedStm = null;
        fenMetadata.resetUnknown();
        currentArrows.clear();
        currentPvs.clear();
    }

    private final Runnable sampleLoop = new Runnable() {
        @Override public void run() {
            try { if (!paused) sampleOnce(); else drainReader(); }
            catch (Throwable t) { Log.e(TAG, "sample error", t); }
            if (worker != null) worker.postDelayed(this, SAMPLE_PERIOD_MS);
        }
    };

    private void drainReader() {
        if (reader == null) return;
        while (true) {
            Image im;
            try { im = reader.acquireNextImage(); }
            catch (Exception e) { break; }
            if (im == null) break;
            im.close();
        }
    }

    private void sampleOnce() {
        if (busy || reader == null) return;
        Image img;
        try { img = reader.acquireLatestImage(); }
        catch (Exception e) { return; }
        if (img == null) return;
        busy = true;
        Bitmap bmp = null;
        try {
            bmp = imageToBitmap(img);
            img.close();
            img = null;

            BoardDetector.Board board = BoardDetector.locate(bmp);

            if (board == null) {
                lostBoardCount++;
                if (lostBoardCount < LOST_BOARD_THRESHOLD) {
                    if (lostBoardCount == 1) panelStatus("Looking for board…");
                    return;
                }
                panelStatus("Board lost (" + lostBoardCount + ")");
                OverlayService.clearAll();
                return;
            }
            lostBoardCount = 0;
            lastKnownBoard = board;

            if ("GAME_OVER".equals(ChessUiState.getStatus(getApplicationContext()))) {
                OverlayService.clearArrowsOnly();
                panelEval("");
                panelStatus("Game finished");
                return;
            }
            Rect screenBounds = boardBoundsOnScreen(board);
            OverlayService.setBoardBounds(screenBounds);

            if (!engineReady) {
                panelStatus("Board found · waiting for engine");
                return;
            }

            if (remoteVisionMode) { processRemoteVisionFrame(bmp, board); return; }
            if (!classifier.isTrained()) {
                boolean ok = classifier.tryBootstrap(bmp, board);
                if (!ok) { tryInitialVisionRead(bmp, board); return; }
                Side detected = classifier.bootstrapSide();
                remoteBottomSide = detected;
                if (detected != userSide) {
                    classifier.reset();
                    panelStatus("Board shows " + detected + " — flip or change colour");
                    OverlayService.setBoardFrameColor(0x66D32F2F);
                    return;
                }
                OverlayService.setBoardFrameColor(0x6600C853);
                confirmedGrid = startingGridFor(userSide);
                fenMetadata.resetToInitialPosition();
                Side uiTurn = ChessUiState.getTurnSide(getApplicationContext());
                observedStm = uiTurn == null ? Side.WHITE : uiTurn;
                candidateGrid = null;
                candidateRepeats = 0;
                panelStatus("Calibrated · you play " + userSide);
                if (observedStm == userSide) {
                    queryEngineAndRender(board, bmp);
                } else {
                    panelStatus(observedStm + "'s turn — waiting");
                }
                return;
            }

            char[][] grid = classifier.classifyBoard(bmp, board);
            if (grid == null) return;

            grid = repairWithMoveLogic(confirmedGrid, grid);

            if (gridsEqual(grid, confirmedGrid)) {
                candidateGrid = null;
                candidateRepeats = 0;
                classifier.commitConfirmed(confirmedGrid, bmp, board);

                if (observedStm == userSide && !lastEngineFen.equals(fenOf(confirmedGrid))) {
                    queryEngineAndRender(board, bmp);
                } else if (observedStm == userSide) {
                    if (currentPvs == null || currentPvs.isEmpty()) {
                        OverlayService.clearArrowsOnly();
                        panelEval("");
                        panelStatus("No move suggestion · check position");
                    } else {
                        repushCurrentArrows(board);
                        panelStatus("Your move · suggestions ready");
                    }
                } else {
                    OverlayService.clearArrowsOnly();
                    panelStatus(observedStm + "'s turn — waiting");
                }
                return;
            }

            if (!gridsEqual(grid, candidateGrid)) {
                candidateGrid = grid;
                candidateRepeats = 1;
                panelStatus("Saw change…");
                return;
            }
            candidateRepeats++;

            if (candidateRepeats < 2) {
                panelStatus("Saw change… confirming");
                return;
            }

            MoveAnalyzer.Result m = MoveAnalyzer.analyze(confirmedGrid, grid);
            Log.i(TAG, "Move attempt: kind=" + m.kind + " mover=" + m.mover
                    + " changes=" + m.changeCount);

            if (m.kind == MoveAnalyzer.Kind.UNKNOWN || m.mover == null) {
                if (candidateRepeats >= 5) {
                    char[][] forced = forceValidGrid(grid);
                    if (forced != null) {
                        confirmedGrid = forced;
                        fenMetadata.resetUnknown();
                        currentPvs.clear();
                        currentArrows.clear();
                        lastEngineFen = "";
                        classifier.commitConfirmed(confirmedGrid, bmp, board);
                        fenMetadata.resetUnknown();
                        currentPvs.clear();
                        currentArrows.clear();
                        lastEngineFen = "";
                        observedStm = ChessUiState.getTurnSide(getApplicationContext());
                        candidateGrid = null;
                        candidateRepeats = 0;
                        OverlayService.clearArrowsOnly();
                        panelEval("");
                        panelStatus(observedStm == null
                                ? "Re-synced · turn unknown"
                                : "Re-synced · checking position");
                        if (observedStm != null && observedStm == userSide) {
                            queryEngineAndRender(board, bmp);
                        }
                    } else {
                        panelStatus("Position unclear · " + m.changeCount + " changed");
                    }
                } else {
                    panelStatus("Unclear change · " + m.changeCount + " sq");
                }
                return;
            }

            FenBuilder.Validation v = FenBuilder.validate(
                    activeBottomSide() == Side.BLACK ? FenBuilder.flip(grid) : grid);
            if (!v.ok) {
                panelStatus("Position invalid (" + v.reason + ") · keeping previous");
                return;
            }

            fenMetadata.recordMove(confirmedGrid, grid, activeBottomSide(), m.mover, m.kind);
            confirmedGrid = grid;
            classifier.commitConfirmed(confirmedGrid, bmp, board);
            observedStm = m.mover == Side.WHITE ? Side.BLACK : Side.WHITE;
            candidateGrid = null;
            candidateRepeats = 0;

            panelStatus(m.mover + " played " + m.kind);

            if (observedStm == userSide) {
                queryEngineAndRender(board, bmp);
            } else {
                OverlayService.clearArrowsOnly();
                currentPvs.clear();
                currentArrows.clear();
                lastDisplayedArrowFen = "";
                panelEval("");
                panelStatus(observedStm + "'s turn — waiting");
                panelEval("");
            }
        } catch (Exception e) {
            Log.w(TAG, "loop iter failed: " + e.getMessage(), e);
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            if (img != null) try { img.close(); } catch (Exception ignored) {}
            busy = false;
        }
    }


    private void tryInitialVisionRead(Bitmap bmp, BoardDetector.Board board) {
        if (visionFallback == null || !visionFallback.hasConfiguredKey()) {
            panelStatus("Show starting position or configure Vision API");
            OverlayService.setBoardFrameColor(0x66FFB300);
            return;
        }

        String hash = visionFallback.boardHash(bmp, board);
        if (!hash.equals(visionCandidateHash)) {
            visionCandidateHash = hash;
            visionStableFrames = 1;
            panelStatus("Board found · confirming…");
            return;
        }
        if (++visionStableFrames < 2 || hash.equals(remoteBoardHash)) return;

        panelStatus("Reading board with AI vision…");
        Side turnHint = ChessUiState.getTurnSide(getApplicationContext());
        VisionFallbackClient.Position pos =
                visionFallback.readPosition(bmp, board, turnHint);
        remoteBoardHash = hash;
        visionCandidateHash = "";
        visionStableFrames = 0;

        if (pos == null) {
            panelStatus("Vision uncertain · keeping last valid position");
            return;
        }

        remoteVisionMode = true;
        remoteBottomSide = pos.bottomSide;
        confirmedGrid = pos.grid;
        fenMetadata.resetUnknown();
        observedStm = pos.sideToMove != null ? pos.sideToMove : turnHint;
        candidateGrid = null;
        candidateRepeats = 0;
        lastEngineFen = "";
        currentPvs.clear();
        currentArrows.clear();

        panelStatus("AI vision recognized board (" + Math.round(pos.confidence * 100) + "%)");
        if (observedStm == null) {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Position read · turn unknown; waiting for turn indicator");
        } else if (observedStm == userSide) {
            queryEngineAndRender(board, bmp);
        } else {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Opponent to move");
        }
    }

    private void processRemoteVisionFrame(Bitmap bmp, BoardDetector.Board board) {
        String hash = visionFallback.boardHash(bmp, board);
        if (hash.equals(remoteBoardHash)) {
            visionCandidateHash = "";
            visionStableFrames = 0;
            if (observedStm == null) {
                Side hint = ChessUiState.getTurnSide(getApplicationContext());
                if (hint != null) {
                    observedStm = hint;
                    if (hint == userSide) queryEngineAndRender(board, bmp);
                    else {
                        OverlayService.clearArrowsOnly();
                        panelEval("");
                        panelStatus("Opponent to move");
                    }
                }
            }
            return;
        }

        if (!hash.equals(visionCandidateHash)) {
            visionCandidateHash = hash;
            visionStableFrames = 1;
            panelStatus("Position changed · confirming…");
            return;
        }
        if (++visionStableFrames < 2) return;

        panelStatus("Updating position with vision…");
        Side turnHint = ChessUiState.getTurnSide(getApplicationContext());
        VisionFallbackClient.Position pos =
                visionFallback.readPosition(bmp, board, turnHint);
        visionCandidateHash = "";
        visionStableFrames = 0;
        if (pos == null) {
            panelStatus("Position unclear · retaining last position");
            return;
        }

        MoveAnalyzer.Result move = MoveAnalyzer.analyze(confirmedGrid, pos.grid);
        observedStm = move.mover != null
                ? (move.mover == Side.WHITE ? Side.BLACK : Side.WHITE)
                : (pos.sideToMove != null ? pos.sideToMove : turnHint);
        confirmedGrid = pos.grid;
        remoteBottomSide = pos.bottomSide;
        remoteBoardHash = hash;
        fenMetadata.resetUnknown();
        lastEngineFen = "";
        lastFailedEngineFen = "";
        currentPvs.clear();
        currentArrows.clear();

        if (observedStm == null) {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Position read · turn unknown; waiting for turn indicator");
        } else if (observedStm == userSide) {
            queryEngineAndRender(board, bmp);
        } else {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Opponent to move");
        }
    }

    private Side activeBottomSide(){return remoteVisionMode?remoteBottomSide:(classifier.isTrained()?classifier.bootstrapSide():Side.WHITE);}
    private char[][] forceValidGrid(char[][] grid) {
        FenBuilder.Validation v = FenBuilder.validate(
                activeBottomSide() == Side.BLACK ? FenBuilder.flip(grid) : grid);
        return v.ok ? grid : null;
    }

    private void queryEngineAndRender(BoardDetector.Board board, Bitmap currentBitmap) {
        if (confirmedGrid == null) return;

        Side uiTurn = ChessUiState.getTurnSide(getApplicationContext());
        if (uiTurn != null) observedStm = uiTurn;
        if (observedStm == null) {
            OverlayService.clearArrowsOnly();
            currentArrows.clear();
            currentPvs.clear();
            panelEval("");
            panelStatus("Turn unknown · waiting for turn indicator");
            return;
        }

        FenBuilder.Validation validation = FenBuilder.validate(
                activeBottomSide() == Side.BLACK
                        ? FenBuilder.flip(confirmedGrid) : confirmedGrid);
        if (!validation.ok) {
            OverlayService.clearArrowsOnly();
            currentArrows.clear();
            currentPvs.clear();
            panelEval("");
            panelStatus("Invalid position: " + validation.reason);
            return;
        }

        String fen = FenBuilder.build(confirmedGrid, activeBottomSide(), observedStm,
                fenMetadata.castlingRights(), fenMetadata.enPassantTarget(),
                fenMetadata.halfmoveClock(), fenMetadata.fullmoveNumber());
        if (fen == null) {
            panelStatus("FEN build failed");
            return;
        }

        if (fen.equals(lastEngineFen)) {
            repushCurrentArrows(board);
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (fen.equals(lastFailedEngineFen) && now < retryFailedEngineAt) return;

        // Never leave recommendations from the previous position visible while
        // a new search is running or when the new search fails.
        lastEngineFen = "";
        currentArrows.clear();
        currentPvs.clear();
        OverlayService.clearArrowsOnly();
        panelEval("");

        int think = Prefs.thinkMs(getApplicationContext());
        int multiPv = Math.max(1, Math.min(3, Prefs.multiPv(getApplicationContext())));
        panelStatus("Analysing · " + think + " ms…");
        try {
            long started = System.currentTimeMillis();
            List<StockfishEngine.Pv> pvs = engine.topMoves(fen, think, multiPv);
            long elapsed = System.currentTimeMillis() - started;

            if (pvs.isEmpty()) {
                lastEngineFen = fen;
                OverlayService.clearArrowsOnly();
                panelEval("");
                panelStatus("No legal move · checkmate or stalemate");
                return;
            }

            currentPvs = new ArrayList<>(pvs);
            currentArrows = buildArrows(currentPvs, board);
            lastEngineFen = fen;
            lastFailedEngineFen = "";
            retryFailedEngineAt = 0L;
            lastDisplayedArrowFen = fen;
            OverlayService.pushArrows(currentArrows, boardBoundsOnScreen(board));

            StockfishEngine.Pv best = pvs.get(0);
            String evaluation = best.mate
                    ? "M" + Math.abs(plyToMate(best.cp))
                    : String.format(java.util.Locale.ROOT, "%+.2f", best.cp / 100.0);
            String depth = best.depth > 0 ? " · d" + best.depth : "";
            panelEval(formatUci(best.uci) + "  " + evaluation + depth);
            panelStatus(fenMetadata.isComplete()
                    ? "Best line ready · " + elapsed + " ms"
                    : "Best line ready · game history unknown");
        } catch (Exception e) {
            Log.w(TAG, "engine query failed", e);
            lastFailedEngineFen = fen;
            retryFailedEngineAt = android.os.SystemClock.elapsedRealtime() + 2500L;
            OverlayService.clearArrowsOnly();
            currentArrows.clear();
            currentPvs.clear();
            panelEval("");
            panelStatus("Engine unavailable · retrying shortly");
        }
    }

    private void repushCurrentArrows(BoardDetector.Board board) {
        if (currentPvs == null || currentPvs.isEmpty()) return;
        // Recalculate from UCI every time: board position and capture scaling may move.
        currentArrows = buildArrows(currentPvs, board);
        OverlayService.pushArrows(currentArrows, boardBoundsOnScreen(board));
    }

    private List<ArrowOverlayView.Arrow> rebuildArrowsForNewBounds(BoardDetector.Board board) {
        return buildArrows(currentPvs, board);
    }

    private List<ArrowOverlayView.Arrow> buildArrows(
            List<StockfishEngine.Pv> pvs, BoardDetector.Board board) {
        List<ArrowOverlayView.Arrow> out = new ArrayList<>();
        if (pvs == null || board == null) return out;

        Side perspective = activeBottomSide();
        float cellX = board.square * capToScreenX;
        float cellY = board.square * capToScreenY;
        float cellAvg = (cellX + cellY) * 0.5f;
        float ox = board.left * capToScreenX;
        float oy = board.top * capToScreenY;

        for (int i = 0; i < Math.min(3, pvs.size()); i++) {
            String uci = pvs.get(i).uci;
            if (uci == null || !uci.matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?")) continue;

            int fromFile = uci.charAt(0) - 'a';
            int fromRank = 8 - (uci.charAt(1) - '0');
            int toFile = uci.charAt(2) - 'a';
            int toRank = 8 - (uci.charAt(3) - '0');

            if (perspective == Side.BLACK) {
                fromFile = 7 - fromFile;
                fromRank = 7 - fromRank;
                toFile = 7 - toFile;
                toRank = 7 - toRank;
            }

            float sx = ox + (fromFile + 0.5f) * cellX;
            float sy = oy + (fromRank + 0.5f) * cellY;
            float ex = ox + (toFile + 0.5f) * cellX;
            float ey = oy + (toRank + 0.5f) * cellY;

            float baseWidth = Math.max(3.5f, Math.min(8.5f, cellAvg * 0.075f));
            float width = baseWidth * (i == 0 ? 1f : (i == 1 ? 0.78f : 0.62f));
            String label = i == 0 ? "1" : (i == 1 ? "2" : "3");
            out.add(new ArrowOverlayView.Arrow(sx, sy, ex, ey,
                    ARROW_COLORS[Math.min(i, ARROW_COLORS.length - 1)], width, label));
        }
        return out;
    }

    private char[][] repairWithMoveLogic(char[][] prev, char[][] curr) {
        if (prev == null || curr == null) return curr;
        char emptiedPiece = 0;
        int emptiedCount = 0, filledCount = 0;
        int[] filledPos = null;
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                char p = prev[r][f] == 0 ? '.' : prev[r][f];
                char c = curr[r][f] == 0 ? '.' : curr[r][f];
                if (p == c) continue;
                if (p != '.' && c == '.') {
                    if (emptiedCount == 0) emptiedPiece = p;
                    emptiedCount++;
                } else if (p == '.' && c != '.') {
                    filledCount++;
                    filledPos = new int[]{r, f};
                }
            }
        }
        if (emptiedCount == 1 && filledCount == 1 && filledPos != null) {
            char arrived = curr[filledPos[0]][filledPos[1]];
            if (Character.isUpperCase(arrived) == Character.isUpperCase(emptiedPiece)
                    && arrived != emptiedPiece) {
                boolean isPromotion = Character.toLowerCase(emptiedPiece) == 'p'
                        && (filledPos[0] == 0 || filledPos[0] == 7);
                if (!isPromotion) {
                    curr[filledPos[0]][filledPos[1]] = emptiedPiece;
                }
            }
        }
        return curr;
    }

    private String fenOf(char[][] grid) {
        if (grid == null) return "";
        if (observedStm == null) return "";
        String f = FenBuilder.build(grid, activeBottomSide(), observedStm,
                fenMetadata.castlingRights(), fenMetadata.enPassantTarget(),
                fenMetadata.halfmoveClock(), fenMetadata.fullmoveNumber());
        return f == null ? "" : f;
    }

    private boolean gridsEqual(char[][] a, char[][] b) {
        if (a == null || b == null) return false;
        for (int r = 0; r < 8; r++) if (!Arrays.equals(a[r], b[r])) return false;
        return true;
    }

    private char[][] startingGridFor(Side userSide) {
        char[][] base = {
            {'r','n','b','q','k','b','n','r'},
            {'p','p','p','p','p','p','p','p'},
            {'.','.','.','.','.','.','.','.'},
            {'.','.','.','.','.','.','.','.'},
            {'.','.','.','.','.','.','.','.'},
            {'.','.','.','.','.','.','.','.'},
            {'P','P','P','P','P','P','P','P'},
            {'R','N','B','Q','K','B','N','R'},
        };
        if (userSide == Side.BLACK) {
            char[][] o = new char[8][8];
            for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) o[r][f] = base[7-r][7-f];
            return o;
        }
        return base;
    }

    private int plyToMate(int cp) { return cp > 0 ? 100000 - cp : -(100000 + cp); }

    private String formatUci(String uci) {
        if (uci == null || uci.length() < 4) return uci == null ? "?" : uci;
        return uci.substring(0, 2) + "→" + uci.substring(2, 4)
                + (uci.length() > 4 ? "=" + Character.toUpperCase(uci.charAt(4)) : "");
    }

    private Rect boardBoundsOnScreen(BoardDetector.Board board) {
        return new Rect(
                Math.round(board.left * capToScreenX),
                Math.round(board.top  * capToScreenY),
                Math.round((board.left + board.side) * capToScreenX),
                Math.round((board.top  + board.side) * capToScreenY));
    }

    private void panelStatus(String s) {
        FloatingPanel p = OverlayService.panel();
        if (p != null) p.setStatus(s);
    }

    private void panelEval(String s) {
        FloatingPanel p = OverlayService.panel();
        if (p != null) p.setEval(s);
    }

    private void setupVirtualDisplay() {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE))
                .getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;

        float maxEdge = Math.max(screenW, screenH);
        float scale = Math.min(1f, 800f / maxEdge);
        captureW = Math.round(screenW * scale);
        captureH = Math.round(screenH * scale);
        density  = dm.densityDpi;
        capToScreenX = (float) screenW / captureW;
        capToScreenY = (float) screenH / captureH;

        Log.i(TAG, "screen=" + screenW + "x" + screenH
                + " capture=" + captureW + "x" + captureH);

        reader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 4);
        virtualDisplay = projection.createVirtualDisplay(
                "OpenChepsVD", captureW, captureH, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, worker);
    }

    private Bitmap imageToBitmap(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        int w = image.getWidth();
        int h = image.getHeight();
        int rowPadding = rowStride - pixelStride * w;
        int bitmapW = w + rowPadding / pixelStride;

        Bitmap raw = Bitmap.createBitmap(bitmapW, h, Bitmap.Config.ARGB_8888);
        buf.rewind();
        raw.copyPixelsFromBuffer(buf);
        if (bitmapW != w) {
            Bitmap cropped = Bitmap.createBitmap(raw, 0, 0, w, h);
            raw.recycle();
            return cropped;
        }
        return raw;
    }

    private void startInForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.notif_channel),
                    NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        Intent stopIntent = new Intent(this, ScreenCaptureService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setSmallIcon(R.drawable.ic_chess_helper)
                .setOngoing(true)
                .addAction(0, "Stop", stopPi)
                .build();

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(7, n);
        }
        startService(new Intent(this, com.opencheps.overlay.OverlayService.class));
    }

    @Override public void onDestroy() {
        if (worker != null) worker.removeCallbacksAndMessages(null);
        try { if (engine != null) engine.stop(); } catch (Exception ignored) {}
        if (virtualDisplay != null) virtualDisplay.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        if (workerThread != null) workerThread.quitSafely();
        stopService(new Intent(this, com.opencheps.overlay.OverlayService.class));
        super.onDestroy();
    }
}
