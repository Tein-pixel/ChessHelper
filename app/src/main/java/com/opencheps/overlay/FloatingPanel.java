package com.opencheps.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.TextView;

import com.opencheps.R;
import com.opencheps.util.Side;

public class FloatingPanel {
    private final Context context;
    private final WindowManager windowManager;
    private View root;
    private WindowManager.LayoutParams layout;
    private TextView statusText;
    private TextView evalText;
    private TextView whiteSide;
    private TextView blackSide;
    private ImageButton playPauseButton;
    private boolean paused = true;
    private Side userSide = Side.WHITE;

    public interface Listener {
        void onPauseToggle(boolean paused);
        void onStop();
        void onRecalibrate();
        void onSideChange(Side newSide);
    }

    private Listener listener;

    public FloatingPanel(Context context) {
        this.context = context;
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @SuppressLint("ClickableViewAccessibility")
    public void attach() {
        if (root != null) return;

        root = LayoutInflater.from(context).inflate(R.layout.floating_panel, null);
        statusText = root.findViewById(R.id.panelStatus);
        evalText = root.findViewById(R.id.panelEval);
        whiteSide = root.findViewById(R.id.sideWhite);
        blackSide = root.findViewById(R.id.sideBlack);
        playPauseButton = root.findViewById(R.id.panelToggle);
        ImageButton stopButton = root.findViewById(R.id.panelStop);
        ImageButton recalibrateButton = root.findViewById(R.id.panelRecal);

        playPauseButton.setImageResource(android.R.drawable.ic_media_play);
        statusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        evalText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        whiteSide.setContentDescription("Play as White");
        blackSide.setContentDescription("Play as Black");
        playPauseButton.setOnClickListener(v -> {
            paused = !paused;
            updatePlayPauseIcon();
            if (listener != null) listener.onPauseToggle(paused);
        });
        stopButton.setOnClickListener(v -> {
            if (listener != null) listener.onStop();
        });
        recalibrateButton.setOnClickListener(v -> {
            if (listener != null) listener.onRecalibrate();
        });

        whiteSide.setOnClickListener(v -> chooseSide(Side.WHITE));
        blackSide.setOnClickListener(v -> chooseSide(Side.BLACK));

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        }

        layout = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type, flags, PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.START;
        layout.x = dp(12);
        layout.y = dp(88);
        if (Build.VERSION.SDK_INT >= 31) {
            layout.setBlurBehindRadius(dp(24));
        }

        View dragHandle = root.findViewById(R.id.panelDragHandle);
        dragHandle.setContentDescription("Drag floating ChessHelper panel");
        dragHandle.setFocusable(true);
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            int startX;
            int startY;
            boolean dragging;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = layout.x;
                        startY = layout.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (Math.hypot(dx, dy) > dp(4)) dragging = true;
                        if (dragging) {
                            int screenWidth = context.getResources()
                                    .getDisplayMetrics().widthPixels;
                            int screenHeight = context.getResources()
                                    .getDisplayMetrics().heightPixels;
                            int maxX = Math.max(0, screenWidth - root.getWidth());
                            int maxY = Math.max(0, screenHeight - root.getHeight());
                            layout.x = Math.max(0, Math.min(maxX, startX + (int) dx));
                            layout.y = Math.max(0, Math.min(maxY, startY + (int) dy));
                            try { windowManager.updateViewLayout(root, layout); }
                            catch (Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return true;
                }
            }
        });

        try {
            windowManager.addView(root, layout);
            root.setAlpha(0f);
            root.setScaleX(0.97f);
            root.setScaleY(0.97f);
            root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start();
        } catch (Exception e) {
            android.util.Log.w("ChessHelper/Panel", "Could not attach floating panel", e);
            root = null;
            layout = null;
            return;
        }

        updateSideButtons();
        updatePlayPauseIcon();
        setStatus("Ready · tap play to scan");
    }

    private void chooseSide(Side side) {
        if (side == userSide) return;
        userSide = side;
        updateSideButtons();
        if (listener != null) listener.onSideChange(side);
    }

    private void updateSideButtons() {
        if (whiteSide == null || blackSide == null) return;
        whiteSide.post(() -> {
            boolean white = userSide == Side.WHITE;
            whiteSide.setBackgroundResource(white
                    ? R.drawable.side_pill_selected : R.drawable.side_pill);
            blackSide.setBackgroundResource(!white
                    ? R.drawable.side_pill_selected : R.drawable.side_pill);
            whiteSide.setTextColor(white ? 0xFFE8ECE8 : 0xFF9AA2A9);
            blackSide.setTextColor(!white ? 0xFFE8ECE8 : 0xFF9AA2A9);
        });
    }

    private void updatePlayPauseIcon() {
        if (playPauseButton == null) return;
        playPauseButton.setImageResource(paused
                ? android.R.drawable.ic_media_play
                : android.R.drawable.ic_media_pause);
        playPauseButton.setContentDescription(paused ? "Start scan" : "Pause scan");
    }

    public void setUserSide(Side side) {
        userSide = side;
        updateSideButtons();
    }

    public void setPaused(boolean value) {
        paused = value;
        updatePlayPauseIcon();
    }

    public void placeBottomLeft(int screenWidth, int screenHeight) {
        if (root == null || layout == null) return;
        root.post(() -> {
            int height = root.getHeight();
            if (height <= 0) height = dp(64);
            layout.x = dp(12);
            layout.y = Math.max(dp(40), screenHeight - height - dp(150));
            try {
                windowManager.updateViewLayout(root, layout);
            } catch (Exception ignored) {}
        });
    }

    public boolean isPaused() {
        return paused;
    }

    public void setStatus(String value) {
        if (statusText != null) {
            statusText.post(() -> statusText.setText(value == null ? "" : value));
        }
    }

    public void setEval(String value) {
        if (evalText != null) {
            evalText.post(() -> evalText.setText(value == null ? "" : value));
        }
    }

    public void detach() {
        if (root != null) {
            try {
                windowManager.removeView(root);
            } catch (Exception ignored) {}
            root = null;
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
