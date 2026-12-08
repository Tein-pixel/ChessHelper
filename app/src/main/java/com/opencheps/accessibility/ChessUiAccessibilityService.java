package com.opencheps.accessibility;

import android.accessibilityservice.AccessibilityService;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.opencheps.util.ChessUiState;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Reads Chess.com status labels and blocks scanning in common online chess clients
 * and browsers. Browser content is never read; the service records only a boolean.
 */
public final class ChessUiAccessibilityService extends AccessibilityService {
    private static final String TAG = "ChessHelper/UIReader";
    private static final String TARGET_PACKAGE = "com.chess";
    private static final Set<String> RESTRICTED_PACKAGES = new HashSet<>(Arrays.asList(
            "com.chess", "org.lichess.mobileapp", "com.chess24.chess",
            "com.chesskid", "com.chessbase", "com.chessfree",
            "com.android.chrome", "com.google.android.apps.chrome",
            "org.mozilla.firefox", "org.mozilla.focus", "com.microsoft.emmx",
            "com.brave.browser", "com.opera.browser", "com.opera.mini.native",
            "com.sec.android.app.sbrowser", "com.vivaldi.browser",
            "com.duckduckgo.mobile.android", "com.kiwibrowser.browser",
            "com.heytap.browser", "com.coloros.browser", "com.mi.globalbrowser",
            "com.android.browser"
    ));
    private static final int MAX_NODES = 360;
    private static final int MAX_DEPTH = 14;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String packageName = event.getPackageName().toString();

        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            ChessUiState.setRestrictedForeground(this,
                    RESTRICTED_PACKAGES.contains(packageName));
            if (!TARGET_PACKAGE.equals(packageName)) ChessUiState.clearTurnState(this);
        }

        // Only inspect the Chess.com UI tree. No browser or other app content
        // is opened, read, copied, persisted or sent to an AI provider.
        if (!TARGET_PACKAGE.equals(packageName)) return;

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
            append(output, node.getText());
            append(output, node.getContentDescription());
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
                "white to move", "white's turn", "white's move", "white to play",
                "white plays", "giliran putih", "putih jalan", "putih bermain")) {
            return "WHITE_TO_MOVE";
        }
        if (containsAny(text,
                "black to move", "black's turn", "black's move", "black to play",
                "black plays", "giliran hitam", "hitam jalan", "hitam bermain")) {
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
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    @Override public void onInterrupt() {
        // Fail closed until another top-level window event establishes the foreground.
        ChessUiState.setRestrictedForeground(this, true);
    }
}
