package com.opencheps.capture;

import com.opencheps.ai.VisionFallbackClient;
import com.opencheps.analysis.AnalysisPosition;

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
import android.widget.Toast;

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
import com.opencheps.vision.PositionLegality;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
    private DisplayManager displayManager;
    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int displayId) {}
                @Override public void onDisplayRemoved(int displayId) {}
                @Override public void onDisplayChanged(int displayId) {
                    if (displayId == android.view.Display.DEFAULT_DISPLAY && worker != null) {
                        worker.post(ScreenCaptureService.this::refreshCaptureMetrics);
                    }
                }
            };
    private ImageReader      reader;
    private HandlerThread    workerThread;
    private Handler          worker;

    private StockfishEngine  engine;
    private boolean engineReady;
    private PieceClassifier classifier;
    private VisionFallbackClient visionFallback;
    private ExecutorService visionExecutor;
    private volatile boolean visionPending = false;
    private String pendingVisionHash = "";
    private String latestObservedBoardHash = "";
    private int boardRedetectCounter = 0;
    private boolean remoteVisionMode=false;
    private Side remoteBottomSide=Side.WHITE;
    private String visionCandidateHash="", remoteBoardHash="";
    private int visionStableFrames=0;

    private int captureW, captureH, density;
    private int screenW, screenH;
    private float capToScreenX = 1f, capToScreenY = 1f;
    private volatile boolean busy = false;
    private volatile boolean paused = true;
    private volatile boolean serviceDestroyed = false;
    private boolean restrictedForegroundBlocked = false;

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
        // A projection token cannot be restored after process death. Never
        // restart a capture session from a null sticky-service intent.
        if (intent == null) {
            Log.w(TAG, "Null restart intent · stopping expired capture session");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        // Hard gate: no scan session without a verified image-capable model.
        if (!ChessUiState.isReaderEnabled(getApplicationContext())) {
            Toast.makeText(this, "Enable Safety Guard before scanning", Toast.LENGTH_LONG).show();
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (!VisionFallbackClient.hasReadyProvider(getApplicationContext())) {
            Toast.makeText(this, "Test a vision API key and model before scanning",
                    Toast.LENGTH_LONG).show();
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        // Ignore accidental duplicate starts; do not replace an active
        // MediaProjection token or create a second engine/worker loop.
        if (projection != null || workerThread != null) {
            Log.w(TAG, "Capture session already active · ignoring duplicate start");
            return START_NOT_STICKY;
        }

        try {
            startInForeground();
        } catch (Exception e) {
            Log.e(TAG, "Could not enter foreground state", e);
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        String sideStr = intent.getStringExtra(EXTRA_USER_SIDE);
        if (sideStr == null) sideStr = Prefs.userSide(this);
        userSide = "b".equals(sideStr) ? Side.BLACK : Side.WHITE;

        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try {
            projection = mpm.getMediaProjection(resultCode, data);
        } catch (Exception e) {
            Log.e(TAG, "MediaProjection acquisition failed", e);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (projection == null) {
            Log.e(TAG, "MediaProjection acquisition failed");
            stopSelf();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }

            @Override public void onCapturedContentResize(int width, int height) {
                if (worker != null) {
                    worker.post(() -> resizeCapture(width, height));
                }
            }
        }, null);

        workerThread = new HandlerThread("oc-worker", Thread.NORM_PRIORITY);
        workerThread.start();
        worker = new Handler(workerThread.getLooper());

        engine = new StockfishEngine();
        classifier = new PieceClassifier();
        visionFallback = new VisionFallbackClient(getApplicationContext());
        visionExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "chesshelper-vision");
            thread.setPriority(Thread.NORM_PRIORITY);
            return thread;
        });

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

        try {
            setupVirtualDisplay();
        } catch (Exception e) {
            Log.e(TAG, "Could not create virtual display", e);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        wirePanel();
        worker.postDelayed(sampleLoop, 1000);
        panelStatus("Connected · tap Play to scan");
        return START_NOT_STICKY;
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
        latestObservedBoardHash = "";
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

        if (!VisionFallbackClient.hasReadyProvider(getApplicationContext())) {
            paused = true;
            OverlayService.clearAll();
            currentPvs.clear();
            currentArrows.clear();
            panelEval("");
            FloatingPanel panel = OverlayService.panel();
            if (panel != null) panel.setPaused(true);
            panelStatus("Vision API not verified · scan paused; retest model");
            drainReader();
            return;
        }

        if (!ChessUiState.isReaderEnabled(getApplicationContext())) {
            if (!restrictedForegroundBlocked) {
                restrictedForegroundBlocked = true;
                OverlayService.clearAll();
                currentPvs.clear();
                currentArrows.clear();
                panelEval("");
                panelStatus("Enable UI Reader safety guard before scanning");
            }
            drainReader();
            return;
        }

        if (ChessUiState.isRestrictedForeground(getApplicationContext())) {
            if (!restrictedForegroundBlocked) {
                restrictedForegroundBlocked = true;
                classifier.reset();
                resetGameState();
                OverlayService.clearAll();
                panelEval("");
                panelStatus("Online chess/browser active · analysis blocked for fair play");
            }
            drainReader();
            return;
        } else if (restrictedForegroundBlocked) {
            restrictedForegroundBlocked = false;
            classifier.reset();
            resetGameState();
            panelStatus("Practice screen detected · analysis unlocked");
        }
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

            BoardDetector.Board board = lastKnownBoard;
            boolean locateAgain = board == null || ++boardRedetectCounter >= 16;
            if (!locateAgain && !BoardDetector.isLikelyBoard(bmp, board)) {
                locateAgain = true;
            }
            if (locateAgain) {
                board = BoardDetector.locate(bmp);
                boardRedetectCounter = 0;
                if (board == null) lastKnownBoard = null;
            }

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
                boolean ok = classifier.tryBootstrap(bmp, board, userSide);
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

            MoveAnalyzer.Result m = MoveAnalyzer.analyze(
                    confirmedGrid, grid, activeBottomSide(),
                    fenMetadata.castlingRights(), fenMetadata.enPassantTarget());
            Log.i(TAG, "Move attempt: kind=" + m.kind + " mover=" + m.mover
                    + " changes=" + m.changeCount);

            if (m.kind == MoveAnalyzer.Kind.UNKNOWN || m.mover == null) {
                if (candidateRepeats >= 5) {
                    OverlayService.clearArrowsOnly();
                    currentPvs.clear();
                    currentArrows.clear();
                    panelEval("");
                    panelStatus("Position change could not be verified · no engine advice");
                } else {
                    panelStatus("Unverified move · checking stability");
                }
                return;
            }

            Side nextSide = m.mover == Side.WHITE ? Side.BLACK : Side.WHITE;
            char[][] standardGrid = activeBottomSide() == Side.BLACK
                    ? FenBuilder.flip(grid) : grid;
            FenBuilder.Validation v = PositionLegality.validate(standardGrid, nextSide);
            if (!v.ok) {
                OverlayService.clearArrowsOnly();
                currentPvs.clear();
                currentArrows.clear();
                panelEval("");
                panelStatus("Illegal or inconsistent position (" + v.reason + ")");
                return;
            }

            fenMetadata.recordMove(confirmedGrid, grid, activeBottomSide(), m.mover, m.kind);
            confirmedGrid = grid;
            classifier.commitConfirmed(confirmedGrid, bmp, board);
            observedStm = nextSide;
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
            panelStatus("Test a vision model before scanning");
            OverlayService.setBoardFrameColor(0x66FFB300);
            return;
        }

        String hash = visionFallback.boardHash(bmp, board);
        latestObservedBoardHash = hash;
        if (visionPending) return;

        if (!hash.equals(visionCandidateHash)) {
            visionCandidateHash = hash;
            visionStableFrames = 1;
            panelStatus("Practice board found · confirming stable position…");
            return;
        }
        if (++visionStableFrames < 2 || hash.equals(remoteBoardHash)) return;

        visionCandidateHash = "";
        visionStableFrames = 0;
        Side turnHint = ChessUiState.getTurnSide(getApplicationContext());
        launchVisionRead(bmp, board, hash, turnHint, false);
    }

    private void launchVisionRead(Bitmap source, BoardDetector.Board board,
                                  String hash, Side turnHint, boolean updateExisting) {
        if (visionPending || visionExecutor == null || source == null || board == null) return;

        int left = Math.max(0, board.left);
        int top = Math.max(0, board.top);
        int side = Math.min(board.side,
                Math.min(source.getWidth() - left, source.getHeight() - top));
        if (side < 64) {
            panelStatus("Board crop is too small · adjust the visible board");
            return;
        }

        final Bitmap snapshot;
        try {
            snapshot = Bitmap.createBitmap(source, left, top, side, side);
        } catch (Exception e) {
            panelStatus("Could not prepare board image");
            return;
        }
        final BoardDetector.Board cropBoard =
                new BoardDetector.Board(0, 0, side, board.confidence);

        pendingVisionHash = hash;
        visionPending = true;
        panelStatus(updateExisting
                ? "AI reading changed practice position…"
                : "AI reading practice board…");

        try {
            visionExecutor.execute(() -> {
                VisionFallbackClient.Position position = null;
                try {
                    position = visionFallback.readPosition(snapshot, cropBoard, turnHint);
                } catch (Throwable error) {
                    Log.w(TAG, "Vision worker failed", error);
                } finally {
                    if (!snapshot.isRecycled()) snapshot.recycle();
                }

                final VisionFallbackClient.Position result = position;
                Handler target = worker;
                if (target == null || serviceDestroyed) return;
                target.post(() -> {
                    visionPending = false;
                    if (serviceDestroyed || paused) return;

                    if (!hash.equals(latestObservedBoardHash)) {
                        panelStatus("Board changed during AI read · confirming newest position");
                        return;
                    }
                    if (visionFallback.lastReadFailed()) {
                        pauseForVisionFailure(visionFallback.lastReadError());
                        return;
                    }

                    if (updateExisting) {
                        acceptRemoteVisionPosition(result, hash, turnHint);
                    } else {
                        acceptInitialVisionPosition(result, hash, turnHint);
                    }
                });
            });
        } catch (Exception rejected) {
            visionPending = false;
            if (!snapshot.isRecycled()) snapshot.recycle();
            panelStatus("AI vision worker unavailable · restart the scan session");
        }
    }

    private void pauseForVisionFailure(String detail) {
        if (visionFallback != null) {
            visionFallback.invalidateReadyProvidersAfterFailure();
        }
        paused = true;
        OverlayService.clearAll();
        currentPvs.clear();
        currentArrows.clear();
        panelEval("");
        FloatingPanel panel = OverlayService.panel();
        if (panel != null) panel.setPaused(true);
        String reason = detail == null || detail.trim().isEmpty()
                ? "API request failed" : detail.trim();
        if (reason.length() > 85) reason = reason.substring(0, 85);
        panelStatus("AI vision error · scan paused · " + reason + " · retest API");
    }

    private void acceptInitialVisionPosition(VisionFallbackClient.Position pos,
                                             String hash, Side turnHint) {
        remoteBoardHash = hash;
        if (pos == null) {
            pauseForVisionFailure("Model returned no valid board");
            return;
        }

        char[][] standardPosition = pos.bottomSide == Side.BLACK
                ? FenBuilder.flip(pos.grid) : pos.grid;
        FenBuilder.Validation validation = pos.sideToMove == null
                ? FenBuilder.validate(standardPosition)
                : PositionLegality.validate(standardPosition, pos.sideToMove);
        if (!validation.ok) {
            pauseForVisionFailure("Rejected board: " + validation.reason);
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

        panelStatus("Practice board verified by vision (" + Math.round(pos.confidence * 100) + "%)");
        BoardDetector.Board currentBoard = lastKnownBoard;
        if (currentBoard == null) {
            pauseForVisionFailure("Board moved before the read completed");
        } else if (observedStm == null) {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Position read · turn unknown; waiting for turn selection");
        } else if (observedStm == userSide) {
            queryEngineAndRender(currentBoard, null);
        } else {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Position read · opponent to move");
        }
    }

    private void acceptRemoteVisionPosition(VisionFallbackClient.Position pos,
                                            String hash, Side turnHint) {
        if (pos == null) {
            pauseForVisionFailure("Model returned no valid updated board");
            return;
        }

        MoveAnalyzer.Result move = MoveAnalyzer.analyze(
                confirmedGrid, pos.grid, remoteBottomSide,
                fenMetadata.castlingRights(), fenMetadata.enPassantTarget());
        Side nextTurn;
        if (pos.bottomSide != remoteBottomSide) {
            nextTurn = pos.sideToMove != null ? pos.sideToMove : turnHint;
        } else if (move.mover != null) {
            nextTurn = move.mover == Side.WHITE ? Side.BLACK : Side.WHITE;
        } else {
            nextTurn = pos.sideToMove != null ? pos.sideToMove : turnHint;
        }

        char[][] standardPosition = pos.bottomSide == Side.BLACK
                ? FenBuilder.flip(pos.grid) : pos.grid;
        FenBuilder.Validation validation = nextTurn == null
                ? FenBuilder.validate(standardPosition)
                : PositionLegality.validate(standardPosition, nextTurn);
        if (!validation.ok) {
            pauseForVisionFailure("Rejected updated board: " + validation.reason);
            return;
        }

        observedStm = nextTurn;
        confirmedGrid = pos.grid;
        remoteBottomSide = pos.bottomSide;
        remoteBoardHash = hash;
        fenMetadata.resetUnknown();
        lastEngineFen = "";
        lastFailedEngineFen = "";
        currentPvs.clear();
        currentArrows.clear();

        BoardDetector.Board currentBoard = lastKnownBoard;
        if (currentBoard == null) {
            pauseForVisionFailure("Board unavailable after update");
        } else if (observedStm == null) {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Position read · turn unknown; waiting for turn selection");
        } else if (observedStm == userSide) {
            queryEngineAndRender(currentBoard, null);
        } else {
            OverlayService.clearArrowsOnly();
            panelEval("");
            panelStatus("Position read · opponent to move");
        }
    }

    private void processRemoteVisionFrame(Bitmap bmp, BoardDetector.Board board) {
        String hash = visionFallback.boardHash(bmp, board);
        latestObservedBoardHash = hash;
        if (hash.equals(remoteBoardHash)) {
            visionCandidateHash = "";
            visionStableFrames = 0;
            if (!visionPending && observedStm == null) {
                Side hint = ChessUiState.getTurnSide(getApplicationContext());
                if (hint != null) {
                    observedStm = hint;
                    if (hint == userSide) queryEngineAndRender(board, null);
                    else {
                        OverlayService.clearArrowsOnly();
                        panelEval("");
                        panelStatus("Practice position read · waiting for your turn");
                    }
                }
            }
            return;
        }

        // Keep screen sampling alive while the cloud request runs; never queue
        // duplicate requests. Any stale response is discarded by hash comparison.
        if (visionPending) return;

        if (!hash.equals(visionCandidateHash)) {
            visionCandidateHash = hash;
            visionStableFrames = 1;
            panelStatus("Practice position changed · confirming…");
            return;
        }
        if (++visionStableFrames < 2) return;

        visionCandidateHash = "";
        visionStableFrames = 0;
        Side turnHint = ChessUiState.getTurnSide(getApplicationContext());
        launchVisionRead(bmp, board, hash, turnHint, true);
    }

    private Side activeBottomSide(){return remoteVisionMode?remoteBottomSide:(classifier.isTrained()?classifier.bootstrapSide():Side.WHITE);}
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

        char[][] normalizedPosition = activeBottomSide() == Side.BLACK
                ? FenBuilder.flip(confirmedGrid) : confirmedGrid;
        FenBuilder.Validation validation = PositionLegality.validate(normalizedPosition, observedStm);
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
            String evaluation = AnalysisPosition.formatEvaluation(best.cp, best.mate,
                    observedStm == Side.BLACK ? "b" : "w");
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
        if (virtualDisplay == null) {
            reader.close();
            reader = null;
            throw new IllegalStateException("Android did not create the screen capture display.");
        }

        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        if (displayManager != null) displayManager.registerDisplayListener(displayListener, worker);
    }

    private void refreshCaptureMetrics() {
        if (serviceDestroyed || virtualDisplay == null) return;
        DisplayMetrics metrics = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE))
                .getDefaultDisplay().getRealMetrics(metrics);
        density = metrics.densityDpi;
        resizeCapture(metrics.widthPixels, metrics.heightPixels);
    }

    private void resizeCapture(int newScreenWidth, int newScreenHeight) {
        if (newScreenWidth <= 0 || newScreenHeight <= 0
                || virtualDisplay == null || projection == null) return;

        if (newScreenWidth != screenW || newScreenHeight != screenH) {
            lastKnownBoard = null;
            boardRedetectCounter = 0;
        }

        float scale = Math.min(1f, 800f / Math.max(newScreenWidth, newScreenHeight));
        int newCaptureWidth = Math.max(1, Math.round(newScreenWidth * scale));
        int newCaptureHeight = Math.max(1, Math.round(newScreenHeight * scale));
        if (newCaptureWidth == captureW && newCaptureHeight == captureH) {
            screenW = newScreenWidth;
            screenH = newScreenHeight;
            capToScreenX = (float) screenW / captureW;
            capToScreenY = (float) screenH / captureH;
            return;
        }

        ImageReader replacement = ImageReader.newInstance(
                newCaptureWidth, newCaptureHeight, PixelFormat.RGBA_8888, 4);
        ImageReader oldReader = reader;
        try {
            virtualDisplay.resize(newCaptureWidth, newCaptureHeight, density);
            virtualDisplay.setSurface(replacement.getSurface());
            reader = replacement;
            screenW = newScreenWidth;
            screenH = newScreenHeight;
            captureW = newCaptureWidth;
            captureH = newCaptureHeight;
            capToScreenX = (float) screenW / captureW;
            capToScreenY = (float) screenH / captureH;
            if (oldReader != null) oldReader.close();
            if (OverlayService.panel() != null) {
                OverlayService.panel().placeBottomLeft(screenW, screenH);
            }
            Log.i(TAG, "capture resized · screen=" + screenW + "x" + screenH
                    + " capture=" + captureW + "x" + captureH);
        } catch (Exception e) {
            try {
                virtualDisplay.setSurface(oldReader == null ? null : oldReader.getSurface());
                virtualDisplay.resize(captureW, captureH, density);
            } catch (Exception rollbackError) {
                Log.w(TAG, "capture resize rollback failed", rollbackError);
            }
            replacement.close();
            Log.w(TAG, "capture resize failed", e);
        }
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
        serviceDestroyed = true;
        if (worker != null) worker.removeCallbacksAndMessages(null);
        if (visionExecutor != null) {
            visionExecutor.shutdownNow();
            visionExecutor = null;
        }
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); }
            catch (Exception ignored) {}
            displayManager = null;
        }
        try { if (engine != null) engine.stop(); } catch (Exception ignored) {}
        if (virtualDisplay != null) virtualDisplay.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        if (workerThread != null) workerThread.quitSafely();
        stopService(new Intent(this, com.opencheps.overlay.OverlayService.class));
        super.onDestroy();
    }
}
