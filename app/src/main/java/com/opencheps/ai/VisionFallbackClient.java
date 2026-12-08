package com.opencheps.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Base64;
import android.util.Log;

import com.opencheps.util.Side;
import com.opencheps.vision.BoardDetector;
import com.opencheps.vision.FenBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

public final class VisionFallbackClient {
    private static final String TAG = "ChessHelper/Vision";
    private final Context context;

    public static final class Position {
        public final char[][] grid;
        public final Side bottomSide;
        public final Side sideToMove;
        public final float confidence;

        Position(char[][] grid, Side bottomSide, Side sideToMove, float confidence) {
            this.grid = grid;
            this.bottomSide = bottomSide;
            this.sideToMove = sideToMove;
            this.confidence = confidence;
        }
    }

    public VisionFallbackClient(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean hasConfiguredKey() {
        return !AiKeyVault.getKey(context, "gemini").isEmpty()
                || !AiKeyVault.getKey(context, "groq").isEmpty()
                || !AiKeyVault.getKey(context, "openrouter").isEmpty();
    }

    public String boardHash(Bitmap source, BoardDetector.Board board) {
        CRC32 crc = new CRC32();
        int left = Math.max(0, board.left);
        int top = Math.max(0, board.top);
        int side = Math.min(board.side,
                Math.min(source.getWidth() - left, source.getHeight() - top));
        if (side <= 0) return "";

        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                int pixel = source.getPixel(left + (x * side) / 32, top + (y * side) / 32);
                crc.update((pixel >> 16) & 255);
                crc.update((pixel >> 8) & 255);
                crc.update(pixel & 255);
            }
        }
        return Long.toHexString(crc.getValue());
    }

    public Position readPosition(Bitmap source, BoardDetector.Board board, Side defaultSideToMove) {
        if (source == null || board == null || !hasConfiguredKey()) return null;

        Bitmap crop = null;
        Bitmap scaled = null;
        try {
            int left = Math.max(0, board.left);
            int top = Math.max(0, board.top);
            int side = Math.min(board.side,
                    Math.min(source.getWidth() - left, source.getHeight() - top));
            if (side < 64) return null;

            crop = Bitmap.createBitmap(source, left, top, side, side);
            scaled = Bitmap.createScaledBitmap(crop, 768, 768, true);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 91, output);
            String image = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);

            String prompt = "Read the chessboard image precisely. Return ONLY one JSON object with keys "
                    + "rows, bottom_side, side_to_move, confidence. rows must contain exactly 8 strings, "
                    + "each exactly 8 characters, in visible screenshot order: top row to bottom row, "
                    + "left to right. White pieces use uppercase KQRBNP; black pieces use lowercase "
                    + "kqrbnp; empty squares use '.'. bottom_side must be WHITE or BLACK. "
                    + "side_to_move must be WHITE, BLACK, or UNKNOWN; only choose a side if a clear "
                    + "turn indicator is visible. confidence must be a number from 0 to 1. Never add "
                    + "pieces, guess hidden squares, return commentary, Markdown, or FEN.";

            String order = AiKeyVault.getModel(context, "provider_order",
                    "gemini,openrouter,groq");
            for (String provider : providerOrder(order)) {
                Position result = null;
                try {
                    if ("gemini".equals(provider)) {
                        String key = AiKeyVault.getKey(context, "gemini");
                        if (!key.isEmpty()) {
                            String selected = AiKeyVault.getModel(context, "gemini",
                                    "gemini-3.5-flash");
                            result = tryGemini(selected, key, prompt, image, defaultSideToMove);
                            if (result == null) {
                                String alternate = "gemini-3.5-flash".equals(selected)
                                        ? "gemini-3.5-flash-lite" : "gemini-3.5-flash";
                                result = tryGemini(alternate, key, prompt, image, defaultSideToMove);
                            }
                        }
                    } else if ("groq".equals(provider)) {
                        String key = AiKeyVault.getKey(context, "groq");
                        if (!key.isEmpty()) {
                            String model = AiKeyVault.getModel(context, "groq",
                                    "qwen/qwen3.8-27b");
                            result = parse(callOpenAiCompatible(
                                    "https://api.groq.com/openai/v1/chat/completions",
                                    key, model, prompt, image, null), defaultSideToMove);
                        }
                    } else if ("openrouter".equals(provider)) {
                        String key = AiKeyVault.getKey(context, "openrouter");
                        if (!key.isEmpty()) {
                            String model = AiKeyVault.getModel(context, "openrouter",
                                    "nvidia/nemotron-3.5-super-vl:free");
                            result = parse(callOpenAiCompatible(
                                    "https://openrouter.ai/api/v1/chat/completions",
                                    key, model, prompt, image, "openrouter"), defaultSideToMove);
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, provider + " vision request failed: " + e.getMessage());
                }
                if (result != null) {
                    Log.i(TAG, "Position recognized through " + provider
                            + " at confidence " + result.confidence);
                    return result;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Vision request failed", e);
        } finally {
            if (scaled != null && !scaled.isRecycled()) scaled.recycle();
            if (crop != null && !crop.isRecycled()) crop.recycle();
        }
        return null;
    }

    private List<String> providerOrder(String order) {
        List<String> result = new ArrayList<>();
        if (order != null) {
            for (String value : order.split(",")) {
                String provider = value.trim().toLowerCase();
                if (("gemini".equals(provider) || "groq".equals(provider)
                        || "openrouter".equals(provider)) && !result.contains(provider)) {
                    result.add(provider);
                }
            }
        }
        if (!result.contains("gemini")) result.add("gemini");
        if (!result.contains("openrouter")) result.add("openrouter");
        if (!result.contains("groq")) result.add("groq");
        return result;
    }

    private Position tryGemini(String model, String key, String prompt, String image,
                               Side defaultSideToMove) {
        try {
            return parse(callGemini(model, key, prompt, image), defaultSideToMove);
        } catch (Exception e) {
            Log.w(TAG, model + " failed: " + e.getMessage());
            return null;
        }
    }

    private String callGemini(String model, String key, String prompt, String image)
            throws Exception {
        JSONObject textPart = new JSONObject().put("text", prompt);
        JSONObject imagePart = new JSONObject().put("inline_data",
                new JSONObject().put("mime_type", "image/jpeg").put("data", image));
        JSONArray parts = new JSONArray().put(textPart).put(imagePart);
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("parts", parts)))
                .put("generationConfig", new JSONObject()
                        .put("temperature", 0)
                        .put("responseMimeType", "application/json"));
        String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent?key=" + key;
        JSONObject response = post(endpoint, body, null);
        JSONArray candidates = response.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            throw new IOException("Gemini returned no candidates");
        }
        JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
        JSONArray responseParts = content == null ? null : content.optJSONArray("parts");
        if (responseParts == null) throw new IOException("Gemini returned no text");
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < responseParts.length(); i++) {
            result.append(responseParts.getJSONObject(i).optString("text", ""));
        }
        return result.toString();
    }

    private String callOpenAiCompatible(String endpoint, String key, String model,
                                        String prompt, String image, String route)
            throws Exception {
        JSONArray content = new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", prompt))
                .put(new JSONObject().put("type", "image_url")
                        .put("image_url", new JSONObject()
                                .put("url", "data:image/jpeg;base64," + image)));
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("messages", new JSONArray().put(new JSONObject()
                        .put("role", "user").put("content", content)))
                .put("temperature", 0)
                .put("max_tokens", 450);
        JSONObject headers = new JSONObject().put("Authorization", "Bearer " + key);
        if ("openrouter".equals(route)) {
            headers.put("HTTP-Referer", "https://github.com/Tein-pixel/ChessHelper");
            headers.put("X-Title", "ChessHelper Android");
        }
        JSONObject response = post(endpoint, body, headers);
        JSONArray choices = response.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            throw new IOException("Provider returned no choices");
        }
        JSONObject message = choices.getJSONObject(0).optJSONObject("message");
        Object value = message == null ? null : message.opt("content");
        if (value instanceof String) return (String) value;
        if (value instanceof JSONArray) {
            JSONArray blocks = (JSONArray) value;
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < blocks.length(); i++) {
                JSONObject block = blocks.optJSONObject(i);
                if (block != null) result.append(block.optString("text", ""));
            }
            return result.toString();
        }
        throw new IOException("Provider returned an unsupported response format");
    }

    private JSONObject post(String endpoint, JSONObject body, JSONObject extraHeaders)
            throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(14000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            if (extraHeaders != null) {
                java.util.Iterator<String> iterator = extraHeaders.keys();
                while (iterator.hasNext()) {
                    String name = iterator.next();
                    connection.setRequestProperty(name, extraHeaders.getString(name));
                }
            }

            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.getOutputStream().write(data);
            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (input == null) throw new IOException("HTTP " + code);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            int total = 0;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > 1024 * 1024) throw new IOException("Response too large");
                output.write(buffer, 0, count);
            }
            input.close();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + ": " + output.toString("UTF-8"));
            }
            return new JSONObject(output.toString("UTF-8"));
        } finally {
            connection.disconnect();
        }
    }

    private Position parse(String raw, Side fallbackSideToMove) {
        try {
            int first = raw.indexOf('{');
            int last = raw.lastIndexOf('}');
            if (first < 0 || last <= first) return null;

            JSONObject object = new JSONObject(raw.substring(first, last + 1));
            JSONArray rows = object.optJSONArray("rows");
            if (rows == null || rows.length() != 8) return null;

            char[][] grid = new char[8][8];
            String allowed = "kqrbnpKQRBNP.";
            for (int row = 0; row < 8; row++) {
                String value = rows.getString(row);
                if (value.length() != 8) return null;
                for (int file = 0; file < 8; file++) {
                    char piece = value.charAt(file);
                    if (allowed.indexOf(piece) < 0) return null;
                    grid[row][file] = piece;
                }
            }

            String bottomText = object.optString("bottom_side", "");
            if (!"WHITE".equalsIgnoreCase(bottomText)
                    && !"BLACK".equalsIgnoreCase(bottomText)) return null;
            Side bottomSide = "BLACK".equalsIgnoreCase(bottomText)
                    ? Side.BLACK : Side.WHITE;
            char[][] standard = bottomSide == Side.BLACK ? FenBuilder.flip(grid) : grid;
            FenBuilder.Validation validation = FenBuilder.validate(standard);
            float confidence = (float) object.optDouble("confidence", 0.0d);
            if (!validation.ok || Float.isNaN(confidence)
                    || confidence < 0.86f || confidence > 1.0f) return null;

            String turn = object.optString("side_to_move", "UNKNOWN");
            Side sideToMove = "WHITE".equalsIgnoreCase(turn) ? Side.WHITE
                    : "BLACK".equalsIgnoreCase(turn) ? Side.BLACK : fallbackSideToMove;
            return new Position(grid, bottomSide, sideToMove, confidence);
        } catch (Exception e) {
            Log.w(TAG, "Invalid board JSON: " + e.getMessage());
            return null;
        }
    }
}
