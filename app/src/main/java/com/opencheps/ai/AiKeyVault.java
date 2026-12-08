package com.opencheps.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class AiKeyVault {
    private static final String PREFS = "chesshelper_ai_secrets";
    private static final String ALIAS = "ChessHelper.AI.Keys.v1";
    private static final String STORE = "AndroidKeyStore";

    private AiKeyVault() {}

    public static void saveKey(Context context, String provider, String value) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String key = value == null ? "" : value.trim();
        if (!key.equals(getKey(context, provider))) clearVisionTest(prefs, provider);
        if (key.isEmpty()) {
            prefs.edit().remove(provider).apply();
            return;
        }

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getKey());
        byte[] encrypted = cipher.doFinal(key.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        ByteBuffer buffer = ByteBuffer.allocate(1 + iv.length + encrypted.length);
        buffer.put((byte) iv.length).put(iv).put(encrypted);
        prefs.edit().putString(provider, Base64.encodeToString(buffer.array(), Base64.NO_WRAP))
                .apply();
    }

    public static String getKey(Context context, String provider) {
        try {
            String stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(provider, null);
            if (stored == null) return "";
            ByteBuffer buffer = ByteBuffer.wrap(Base64.decode(stored, Base64.NO_WRAP));
            int ivLength = buffer.get() & 255;
            byte[] iv = new byte[ivLength];
            buffer.get(iv);
            byte[] encrypted = new byte[buffer.remaining()];
            buffer.get(encrypted);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    public static void saveModel(Context context, String id, String model) {
        if (model == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String previous = prefs.getString(id + "_model", null);
        if (previous != null && !previous.equals(model.trim())) clearVisionTest(prefs, id);
        prefs.edit().putString(id + "_model", model.trim()).apply();
    }

    public static String getModel(Context context, String id, String fallback) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(id + "_model", fallback);
    }

    public static void markVisionProviderTest(Context context, String provider,
                                               String model, String key,
                                               boolean passed, String error) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(provider + "_vision_test_model", model == null ? "" : model)
                .putString(provider + "_vision_test_key_hash", fingerprint(key))
                .putBoolean(provider + "_vision_test_passed", passed)
                .putString(provider + "_vision_test_error",
                        passed || error == null ? "" : error.trim())
                .apply();
    }

    public static boolean isVisionProviderReady(Context context, String provider, String model) {
        String key = getKey(context, provider);
        if (key.isEmpty() || model == null || model.trim().isEmpty()) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(provider + "_vision_test_passed", false)
                && model.equals(prefs.getString(provider + "_vision_test_model", ""))
                && fingerprint(key).equals(
                        prefs.getString(provider + "_vision_test_key_hash", ""));
    }

    public static String getVisionTestError(Context context, String provider) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(provider + "_vision_test_error", "");
    }

    public static boolean hasAnyReadyVisionProvider(Context context) {
        return isVisionProviderReady(context, "gemini",
                    getModel(context, "gemini", "gemini-3.5-flash"))
                || isVisionProviderReady(context, "groq",
                    getModel(context, "groq", "qwen/qwen3.8-27b"))
                || isVisionProviderReady(context, "openrouter",
                    getModel(context, "openrouter",
                            "nvidia/nemotron-3.5-super-vl:free"));
    }

    private static void clearVisionTest(SharedPreferences prefs, String provider) {
        prefs.edit()
                .remove(provider + "_vision_test_model")
                .remove(provider + "_vision_test_key_hash")
                .remove(provider + "_vision_test_passed")
                .remove(provider + "_vision_test_error")
                .apply();
    }

    private static String fingerprint(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value.trim()).getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                out.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            }
            return out.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static SecretKey getKey() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        java.security.Key old = store.getKey(ALIAS, null);
        if (old instanceof SecretKey) return (SecretKey) old;

        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build());
        return generator.generateKey();
    }
}
