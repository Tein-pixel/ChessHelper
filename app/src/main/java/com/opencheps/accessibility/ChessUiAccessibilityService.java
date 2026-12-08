package com.opencheps.accessibility;

import android.accessibilityservice.AccessibilityService;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.opencheps.util.ChessUiState;

import java.util.Locale;

/**
 * Optional, Chess.com-only UI status reader.
 *
 * It reads a small set of visible status labels from the Chess.com app's
 * accessibility tree. It does not click, tap, swipe, or control the game.
 * Raw UI text is inspected in memory and is never stored or transmitted.
 */
public final class ChessUiAccessibilityService extends AccessibilityService {
    private static final String TAG = "ChessHelper/UIReader";
    private static final String TARGET_PACKAGE = "com.chess";
    private static final int MAX_NODES = 360;
    private static final int MAX_DEPTH = 14;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;

        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            boolean chessCom = TARGET_PACKAGE.contentEquals(event.getPackageName());
            if (chessCom) ChessUiState.setChessComForeground(this, true);
            else ChessUiState.clearChessComState(this);
        }

        // Only read the accessibility tree of Chess.com. Other apps are used
        // only for the foreground boolean needed by the fair-play gate.
        if (!TARGET_PACKAGE.contentEquals(event.getPackageName())) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        try {
            StringBuilder visibleText = new StringBuilder(512);
            int[] budget = new int[]{MAX_NODES};
            collectVisibleText(root, visibleText, 0, budget);

            String status = classify(visibleText.toString());
            if (!"UNKNOWN".equals(status)) {
                ChessUiState.publish(this, status);
                Log.d(TAG, "Chess.com UI state: " + status);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not inspect Chess.com UI", e);
        } finally {
            root.recycle();
        }
    }

    private void collectVisibleText(AccessibilityNodeInfo node,
                                    StringBuilder output,
                                    int depth,
                                    int[] budget) {
        if (node == null || depth > MAX_DEPTH || budget[0] <= 0) return;
        budget[0]--;

        if (node.isVisibleToUser()) {
            CharSequence text = node.getText();
            CharSequence description = node.getContentDescription();
            append(output, text);
            append(output, description);
        }

        int children = node.getChildCount();
        for (int i = 0; i < children && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                try {
                    collectVisibleText(child, output, depth + 1, budget);
                } finally {
                    child.recycle();
                }
            }
        }
    }

    private void append(StringBuilder output, CharSequence value) {
        if (value == null || value.length() == 0 || output.length() > 12000) return;
        output.append(' ').append(value).append(' ');
    }

    private String classify(String raw) {
        String text = raw.toLowerCase(Locale.ROOT)
                .replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .replace('\u00a0', ' ');

        if (containsAny(text,
                "game over", "game finished", "you won", "you lost",
                "white wins", "black wins", "draw by", "game drawn",
                "permainan selesai", "permainan berakhir", "remis")) {
            return "GAME_OVER";
        }

        if (containsAny(text,
                "white to move", "white's turn", "white's move",
                "white to play", "white plays", "giliran putih",
                "putih jalan", "putih bermain")) {
            return "WHITE_TO_MOVE";
        }

        if (containsAny(text,
                "black to move", "black's turn", "black's move",
                "black to play", "black plays", "giliran hitam",
                "hitam jalan", "hitam bermain")) {
            return "BLACK_TO_MOVE";
        }

        if (containsAny(text,
                "your move", "your turn", "it's your turn",
                "giliran anda", "giliranmu", "langkah anda")) {
            return "YOUR_TURN";
        }

        if (containsAny(text,
                "opponent's turn", "opponent's move", "opponent to move",
                "opponent turn", "giliran lawan", "lawan bermain")) {
            return "OPPONENT_TURN";
        }

        return "UNKNOWN";
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) return true;
        }
        return false;
    }

    @Override
    public void onInterrupt() {
        // Fail closed until a new top-level window event establishes the foreground.
        ChessUiState.setChessComForeground(this, true);
    }
}
