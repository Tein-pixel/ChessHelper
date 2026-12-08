package com.opencheps.ai;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Live list of OpenRouter models which accept image input and have a genuinely free variant. */
public final class AiModelCatalog {
    private static final String TAG = "ChessHelper/Catalog";

    public static final class Model {
        public final String id;
        public final String name;
        public Model(String id, String name) {
            this.id = id;
            this.name = name;
        }
        @Override public String toString() {
            return name + "  ·  " + id;
        }
    }

    private AiModelCatalog() {}

    public static List<Model> defaults() {
        List<Model> list = new ArrayList<>();
        list.add(new Model("openrouter/free", "Auto · free vision router"));
        list.add(new Model("nvidia/nemotron-3.5-super-vl:free", "Nemotron 3.5 Super VL"));
        list.add(new Model("google/gemma-4-26b-a4b-it:free", "Gemma 4 26B A4B"));
        list.add(new Model("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
                "Nemotron 3 Nano Omni"));
        return list;
    }

    public static List<Model> fetchFreeImageModels(String apiKey) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("https://openrouter.ai/api/v1/models?input_modalities=image&max_price=0");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("Accept", "application/json");
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }

            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (input == null) throw new IllegalStateException("Catalog HTTP " + code);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            int total = 0;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > 3 * 1024 * 1024) throw new IllegalStateException("Catalog response too large");
                output.write(buffer, 0, count);
            }
            input.close();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("Catalog HTTP " + code);
            }

            JSONObject root = new JSONObject(output.toString("UTF-8"));
            JSONArray data = root.optJSONArray("data");
            List<Model> models = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (int i = 0; data != null && i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", "");
                if (id.isEmpty() || !id.endsWith(":free") || seen.contains(id)) continue;

                JSONObject architecture = item.optJSONObject("architecture");
                JSONArray modalities = architecture == null
                        ? null : architecture.optJSONArray("input_modalities");
                boolean acceptsImage = false;
                for (int m = 0; modalities != null && m < modalities.length(); m++) {
                    if ("image".equalsIgnoreCase(modalities.optString(m))) {
                        acceptsImage = true;
                        break;
                    }
                }
                if (!acceptsImage) continue;

                JSONObject pricing = item.optJSONObject("pricing");
                if (pricing == null
                        || !isFreePrice(pricing, "prompt")
                        || !isFreePrice(pricing, "completion")
                        || !isFreePrice(pricing, "image")
                        || !isFreePrice(pricing, "request")) continue;

                String name = item.optString("name", id);
                models.add(new Model(id, name));
                seen.add(id);
            }

            Collections.sort(models, new Comparator<Model>() {
                @Override public int compare(Model a, Model b) {
                    return a.name.compareToIgnoreCase(b.name);
                }
            });

            List<Model> result = defaults();
            for (Model model : models) {
                boolean exists = false;
                for (Model current : result) {
                    if (current.id.equals(model.id)) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) result.add(model);
            }
            return result;
        } catch (Exception e) {
            Log.w(TAG, "Could not refresh free vision catalog", e);
            throw e;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Missing price fields are not applicable; present malformed/non-zero fields fail closed. */
    private static boolean isFreePrice(JSONObject pricing, String field) {
        if (!pricing.has(field) || pricing.isNull(field)) return true;
        Object raw = pricing.opt(field);
        if (raw == null) return true;
        try {
            return Double.parseDouble(String.valueOf(raw)) == 0.0d;
        } catch (Exception ignored) {
            return false;
        }
    }
}
