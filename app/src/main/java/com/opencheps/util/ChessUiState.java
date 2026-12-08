package com.opencheps.util;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;

public final class ChessUiState {
    private static final String PREFS = "chesshelper_ui_state";
    private static final String KEY_STATUS = "status";
    private static final String KEY_UPDATED = "updated_at";
    private static final String KEY_CHESS_COM_FOREGROUND = "chess_com_foreground";
    private static final long FRESH_FOR_MS = 4500L;

    private ChessUiState() {}

    /** Stores only a normalized chess status. No raw screen text is persisted. */
    public static void publish(Context context, String status) {
        if (context == null || status == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STATUS, status)
                .putLong(KEY_UPDATED, System.currentTimeMillis())
                .apply();
    }

    public static String getStatus(Context context) {
        if (context == null) return "UNKNOWN";
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long updated = prefs.getLong(KEY_UPDATED, 0L);
        if (updated <= 0L || System.currentTimeMillis() - updated > FRESH_FOR_MS) {
            return "UNKNOWN";
        }
        return prefs.getString(KEY_STATUS, "UNKNOWN");
    }

    /** Tracks only whether Chess.com is foreground; no other package names are persisted. */
    public static void setChessComForeground(Context context, boolean foreground) {
        if (context == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_CHESS_COM_FOREGROUND, foreground).apply();
    }

    public static boolean isChessComForeground(Context context) {
        return context != null && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_CHESS_COM_FOREGROUND, false);
    }

    /** Clears Chess.com turn hints after leaving the app. */
    public static void clearChessComState(Context context) {
        if (context == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_CHESS_COM_FOREGROUND, false)
                .putString(KEY_STATUS, "UNKNOWN")
                .putLong(KEY_UPDATED, 0L)
                .apply();
    }

    /** Returns a turn hint only while it is recent. Null means no reliable hint. */
    public static Side getTurnSide(Context context) {
        if (context == null) return null;

        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long updated = prefs.getLong(KEY_UPDATED, 0L);
        if (updated <= 0L || System.currentTimeMillis() - updated > FRESH_FOR_MS) {
            return null;
        }

        String status = prefs.getString(KEY_STATUS, "UNKNOWN");
        if ("WHITE_TO_MOVE".equals(status)) return Side.WHITE;
        if ("BLACK_TO_MOVE".equals(status)) return Side.BLACK;

        String userSide = Prefs.userSide(context);
        Side selected = "b".equals(userSide) ? Side.BLACK : Side.WHITE;
        if ("YOUR_TURN".equals(status)) return selected;
        if ("OPPONENT_TURN".equals(status)) {
            return selected == Side.WHITE ? Side.BLACK : Side.WHITE;
        }
        return null;
    }

    public static boolean isReaderEnabled(Context context) {
        if (context == null) return false;
        String enabled = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;

        String serviceClass = "com.opencheps.accessibility.ChessUiAccessibilityService";
        for (String entry : enabled.split(":")) {
            ComponentName component = ComponentName.unflattenFromString(entry);
            if (component != null
                    && context.getPackageName().equals(component.getPackageName())
                    && serviceClass.equals(component.getClassName())) {
                return true;
            }
        }
        return false;
    }
}
