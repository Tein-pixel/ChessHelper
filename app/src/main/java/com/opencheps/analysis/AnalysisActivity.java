package com.opencheps.analysis;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.opencheps.R;
import com.opencheps.engine.StockfishEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AnalysisActivity extends AppCompatActivity {
    private EditText fenInput;
    private Button analyzeButton;
    private SeekBar timeBar;
    private SeekBar linesBar;
    private TextView timeLabel;
    private TextView linesLabel;
    private TextView statusText;
    private TextView evaluationText;
    private TextView insightText;
    private LinearLayout variationContainer;
    private ChessBoardView boardView;

    private final ExecutorService engineWorker = Executors.newSingleThreadExecutor();
    private StockfishEngine engine;
    private final List<StockfishEngine.Pv> currentLines = new ArrayList<>();
    private String currentFen = AnalysisPosition.START_FEN;
    private String currentSideToMove = "w";
    private int selectedLine = 0;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_analysis);

        fenInput = findViewById(R.id.analysisFen);
        analyzeButton = findViewById(R.id.analysisRun);
        timeBar = findViewById(R.id.analysisTime);
        linesBar = findViewById(R.id.analysisLines);
        timeLabel = findViewById(R.id.analysisTimeLabel);
        linesLabel = findViewById(R.id.analysisLinesLabel);
        statusText = findViewById(R.id.analysisStatus);
        evaluationText = findViewById(R.id.analysisEvaluation);
        insightText = findViewById(R.id.analysisInsight);
        variationContainer = findViewById(R.id.analysisVariations);
        boardView = findViewById(R.id.analysisBoard);

        fenInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        fenInput.setText(AnalysisPosition.START_FEN);
        boardView.setPosition(AnalysisPosition.START_FEN, "");

        timeBar.setMax(27);
        timeBar.setProgress(12);
        linesBar.setMax(2);
        linesBar.setProgress(2);
        updateControlLabels();
        timeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                updateControlLabels();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        linesBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                updateControlLabels();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        findViewById(R.id.analysisBack).setOnClickListener(v -> finish());
        findViewById(R.id.analysisReset).setOnClickListener(v -> {
            fenInput.setText(AnalysisPosition.START_FEN);
            currentFen = AnalysisPosition.START_FEN;
            currentSideToMove = "w";
            boardView.setPosition(AnalysisPosition.START_FEN, "");
            statusText.setText("Starting position loaded.");
            evaluationText.setText("No analysis yet");
            insightText.setText("Choose Analyze to calculate the best continuation.");
            currentLines.clear();
            variationContainer.removeAllViews();
        });
        analyzeButton.setOnClickListener(v -> analyze());
        statusText.setText("Offline engine ready · paste a FEN or use the starting position");
        evaluationText.setText("Waiting for analysis");
        insightText.setText("The board and arrows are generated from Stockfish's legal principal variations.");
    }

    private void updateControlLabels() {
        int ms = 400 + timeBar.getProgress() * 100;
        timeLabel.setText("Search time  ·  " + ms + " ms");
        linesLabel.setText("Candidate lines  ·  " + (linesBar.getProgress() + 1));
    }

    private void analyze() {
        String fen = fenInput.getText() == null ? "" : fenInput.getText().toString().trim();
        if (!AnalysisPosition.isValidFen(fen)) {
            statusText.setText("FEN is invalid · check the 8 ranks, side to move and counters");
            return;
        }
        if (engineWorker.isShutdown()) {
            statusText.setText("Analysis screen is closed. Reopen it to start a new session.");
            return;
        }

        currentFen = fen;
        String[] fields = fen.split("\\s+");
        currentSideToMove = fields[1];
        selectedLine = 0;
        currentLines.clear();
        variationContainer.removeAllViews();
        boardView.setPosition(fen, "");
        evaluationText.setText("Calculating…");
        insightText.setText("Stockfish is checking candidate moves and replies.");
        statusText.setText("Starting local Stockfish engine…");
        analyzeButton.setEnabled(false);
        analyzeButton.setText("Analyzing…");

        final int searchTime = 400 + timeBar.getProgress() * 100;
        final int count = linesBar.getProgress() + 1;
        engineWorker.execute(() -> {
            try {
                if (engine == null) {
                    engine = new StockfishEngine();
                    engine.start(getApplicationContext());
                }
                List<StockfishEngine.Pv> result = engine.topMoves(fen, searchTime, count);
                runOnUiThread(() -> {
                    if (!isFinishing()) showResults(result, fen);
                });
            } catch (Exception error) {
                String message = error.getMessage() == null
                        ? "Unknown engine error" : error.getMessage();
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    statusText.setText("Engine error · " + message);
                    evaluationText.setText("No result");
                    insightText.setText("Check that the APK includes the Stockfish binary for this CPU.");
                    analyzeButton.setEnabled(true);
                    analyzeButton.setText("Analyze position");
                });
            }
        });
    }

    private void showResults(List<StockfishEngine.Pv> result, String fen) {
        analyzeButton.setEnabled(true);
        analyzeButton.setText("Analyze position");
        if (result == null || result.isEmpty()) {
            statusText.setText("Analysis complete · no legal move returned");
            evaluationText.setText("Checkmate or stalemate");
            insightText.setText("This position has no available legal continuation.");
            boardView.setPosition(fen, "");
            return;
        }
        currentLines.clear();
        currentLines.addAll(result);
        statusText.setText("Analysis complete · " + result.size()
                + " line(s) · local Stockfish");
        selectLine(0);
    }

    private void selectLine(int index) {
        if (index < 0 || index >= currentLines.size()) return;
        selectedLine = index;
        StockfishEngine.Pv pv = currentLines.get(index);
        boardView.setPosition(currentFen, pv.uci);
        evaluationText.setText(AnalysisPosition.formatEvaluation(
                pv.cp, pv.mate, currentSideToMove)
                + (pv.depth > 0 ? "   ·   depth " + pv.depth : ""));
        insightText.setText(AnalysisPosition.tacticalHint(currentFen, pv, currentSideToMove)
                + "\n" + AnalysisPosition.continuationHint(pv.line));
        renderVariations();
    }

    private void renderVariations() {
        variationContainer.removeAllViews();
        for (int i = 0; i < currentLines.size(); i++) {
            final int index = i;
            StockfishEngine.Pv pv = currentLines.get(i);
            TextView row = new TextView(this);
            String title = "LINE " + (i + 1) + (i == 0 ? "  ·  BEST" : "  ·  ALTERNATIVE");
            String moves = AnalysisPosition.formatLine(pv.line, 8);
            String score = AnalysisPosition.formatEvaluation(pv.cp, pv.mate, currentSideToMove);
            String depth = pv.depth > 0 ? "  ·  depth " + pv.depth : "";
            row.setText(title + "\n" + moves + "\n" + score + depth);
            row.setTextSize(11);
            row.setTextColor(i == selectedLine ? 0xFFE8F3ED : 0xFFBEC7C2);
            row.setLineSpacing(dp(2), 1.0f);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackground(makeVariationBackground(i == selectedLine));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> selectLine(index));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(7);
            variationContainer.addView(row, params);
        }
    }

    private GradientDrawable makeVariationBackground(boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? 0xFF1B332A : 0xFF151A20);
        bg.setCornerRadius(dp(13));
        bg.setStroke(dp(1), selected ? 0xFF2D9D70 : 0xFF2A3038);
        return bg;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        if (engine != null) {
            StockfishEngine active = engine;
            engine = null;
            new Thread(active::stop, "chesshelper-engine-stop").start();
        }
        engineWorker.shutdownNow();
        super.onDestroy();
    }
}
