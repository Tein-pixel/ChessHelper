package com.opencheps.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.opencheps.R;
import com.opencheps.ai.AiSettingsActivity;
import com.opencheps.analysis.AnalysisActivity;
import com.opencheps.ai.VisionFallbackClient;
import com.opencheps.capture.ScreenCaptureService;
import com.opencheps.util.ChessUiState;
import com.opencheps.util.Prefs;

public class MainActivity extends AppCompatActivity {
    private Button analysisButton;
    private Button overlayButton;
    private Button connectButton;
    private Button stopButton;
    private Button modelsButton;
    private Button accessibilityButton;
    private TextView accessibilityStatus;
    private TextView statusText;
    private TextView visionStatus;
    private TextView thinkLabel;
    private TextView linesLabel;
    private SeekBar thinkBar;
    private SeekBar linesBar;
    private RadioGroup sideGroup;
    private RadioButton whiteSide;
    private RadioButton blackSide;
    private MediaProjectionManager projectionManager;

    private final ActivityResultLauncher<Intent> projectionLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    String side = blackSide.isChecked() ? "b" : "w";
                    Prefs.setUserSide(this, side);

                    Intent service = new Intent(this, ScreenCaptureService.class);
                    service.putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.getResultCode());
                    service.putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.getData());
                    service.putExtra(ScreenCaptureService.EXTRA_USER_SIDE, side);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
                    else startService(service);

                    statusText.setText("Connected · tap Play in the floating panel");
                    connectButton.setEnabled(false);
                    stopButton.setEnabled(true);
                    moveTaskToBack(true);
                } else {
                    toast("Screen capture was not allowed");
                }
            });

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        analysisButton = findViewById(R.id.btnOfflineAnalysis);
        analysisButton.setOnClickListener(v ->
                startActivity(new Intent(this, AnalysisActivity.class)));
        overlayButton = findViewById(R.id.btnOverlay);
        connectButton = findViewById(R.id.btnStart);
        stopButton = findViewById(R.id.btnStop);
        modelsButton = findViewById(R.id.btnAiSettings);
        accessibilityButton = findViewById(R.id.btnAccessibility);
        accessibilityStatus = findViewById(R.id.accessibilityStatus);
        statusText = findViewById(R.id.status);
        visionStatus = findViewById(R.id.visionStatus);
        thinkLabel = findViewById(R.id.thinkLabel);
        linesLabel = findViewById(R.id.multiPvLabel);
        thinkBar = findViewById(R.id.thinkBar);
        linesBar = findViewById(R.id.multiPvBar);
        statusText.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        thinkBar.setContentDescription("Stockfish analysis time, in milliseconds");
        linesBar.setContentDescription("Number of engine candidate lines");
        sideGroup = findViewById(R.id.sideGroup);
        whiteSide = findViewById(R.id.sideWhite);
        blackSide = findViewById(R.id.sideBlack);

        SharedPreferences preferences = Prefs.get(this);
        int thinkMs = preferences.getInt(Prefs.KEY_THINK_MS, 1500);
        int lines = preferences.getInt(Prefs.KEY_MULTIPV, 2);
        String side = preferences.getString(Prefs.KEY_USER_SIDE, "w");

        thinkBar.setMax(3700);
        thinkBar.setProgress(Math.max(0, Math.min(3700, thinkMs - 300)));
        linesBar.setMax(2);
        linesBar.setProgress(Math.max(0, Math.min(2, lines - 1)));
        updateEngineLabels(thinkMs, lines);
        if ("b".equals(side)) blackSide.setChecked(true);
        else whiteSide.setChecked(true);
        updateSidePills();

        thinkBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                int ms = value + 300;
                thinkLabel.setText("Engine  ·  " + ms + " ms");
                preferences.edit().putInt(Prefs.KEY_THINK_MS, ms).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        linesBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                int count = value + 1;
                linesLabel.setText("Lines  ·  " + count);
                preferences.edit().putInt(Prefs.KEY_MULTIPV, count).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        sideGroup.setOnCheckedChangeListener((group, checkedId) -> {
            Prefs.setUserSide(this, checkedId == R.id.sideBlack ? "b" : "w");
            updateSidePills();
        });

        overlayButton.setOnClickListener(v -> requestOverlayPermission());
        connectButton.setOnClickListener(v -> connectScreen());
        stopButton.setOnClickListener(v -> stopSession());
        modelsButton.setOnClickListener(v ->
                startActivity(new Intent(this, AiSettingsActivity.class)));
        accessibilityButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        if (Build.VERSION.SDK_INT >= 33) {
            ActivityCompat.requestPermissions(this,
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }


    private boolean connectionCheckRunning;

    private void connectScreen() {
        if (connectionCheckRunning) return;
        if (!VisionFallbackClient.hasReadyProvider(this)) {
            toast("Test at least one vision API key + model before scanning");
            startActivity(new Intent(this, AiSettingsActivity.class));
            return;
        }
        if (!ChessUiState.isReaderEnabled(this)) {
            toast("Enable Safety Guard first");
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow the floating window first");
            requestOverlayPermission();
            return;
        }

        connectionCheckRunning = true;
        connectButton.setEnabled(false);
        statusText.setText("Checking live AI model connection…");
        new Thread(() -> {
            boolean ready = VisionFallbackClient.verifyAtLeastOneProvider(
                    getApplicationContext());
            runOnUiThread(() -> {
                connectionCheckRunning = false;
                refreshReadiness();
                if (!ready) {
                    statusText.setText("AI model unavailable · screen scan blocked");
                    toast("Vision API is failing. Retest the key/model in settings.");
                    startActivity(new Intent(this, AiSettingsActivity.class));
                    return;
                }
                statusText.setText("AI online · requesting screen permission");
                projectionLauncher.launch(projectionManager.createScreenCaptureIntent());
            });
        }, "chesshelper-live-preflight").start();
    }

    private void updateEngineLabels(int thinkMs, int count) {
        thinkLabel.setText("Engine  ·  " + thinkMs + " ms");
        linesLabel.setText("Lines  ·  " + count);
    }

    private void updateSidePills() {
        boolean white = whiteSide.isChecked();
        whiteSide.setBackgroundResource(white
                ? R.drawable.side_pill_selected : R.drawable.side_pill);
        blackSide.setBackgroundResource(!white
                ? R.drawable.side_pill_selected : R.drawable.side_pill);
        whiteSide.setTextColor(white ? 0xFFE8ECE8 : 0xFF929BA4);
        blackSide.setTextColor(!white ? 0xFFE8ECE8 : 0xFF929BA4);
    }

    private void refreshAccessibilityState() {
        boolean enabled = ChessUiState.isReaderEnabled(this);
        accessibilityButton.setText(enabled ? "Enabled · Settings" : "Enable");
        accessibilityStatus.setText(enabled
                ? (ChessUiState.isRestrictedForeground(this)
                    ? "Online chess/browser active · analysis blocked"
                    : "Safety guard active · required before scanning")
                : "Required safety guard · tap Enable");
    }

    private void stopSession() {
        stopService(new Intent(this, ScreenCaptureService.class));
        statusText.setText("Disconnected");
        stopButton.setEnabled(false);
        refreshReadiness();
    }

    @Override protected void onResume() {
        super.onResume();
        boolean allowed = Settings.canDrawOverlays(this);
        overlayButton.setText(allowed ? "Overlay allowed" : "Allow overlay");
        refreshReadiness();
        refreshAccessibilityState();
    }

    private void refreshReadiness() {
        boolean aiReady = VisionFallbackClient.hasReadyProvider(this);
        if (visionStatus != null) {
            visionStatus.setText(aiReady
                    ? "Vision AI verified · ready for practice-board scanning"
                    : "Vision AI not tested · scanning is locked");
            visionStatus.setTextColor(aiReady ? 0xFF9BC9A9 : 0xFFE0B28D);
        }
        connectButton.setEnabled(Settings.canDrawOverlays(this)
                && ChessUiState.isReaderEnabled(this) && aiReady);
    }

    private void requestOverlayPermission() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
