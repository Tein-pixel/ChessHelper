package com.opencheps.ai;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.opencheps.R;

import java.util.ArrayList;
import java.util.List;

public class AiSettingsActivity extends AppCompatActivity {
    private EditText geminiKey;
    private EditText groqKey;
    private EditText openRouterKey;
    private Spinner geminiModel;
    private Spinner groqModel;
    private Spinner openRouterModel;
    private Spinner providerOrder;
    private TextView catalogStatus;
    private TextView geminiTestStatus;
    private TextView groqTestStatus;
    private TextView openRouterTestStatus;
    private Button geminiTestButton;
    private Button groqTestButton;
    private Button openRouterTestButton;
    private List<AiModelCatalog.Model> openRouterModels = AiModelCatalog.defaults();

    private static final String[] GEMINI_IDS = {
            "gemini-3.5-flash",
            "gemini-3.5-flash-lite"
    };
    private static final String[] GEMINI_LABELS = {
            "Gemini 3.5 Flash",
            "Gemini 3.5 Flash-Lite"
    };
    private static final String[] GROQ_IDS = {
            "qwen/qwen3.8-27b"
    };
    private static final String[] GROQ_LABELS = {
            "Qwen 3.8 27B · Vision"
    };
    private static final String[] ORDER_LABELS = {
            "Gemini → OpenRouter → Groq",
            "OpenRouter → Gemini → Groq",
            "Groq → Gemini → OpenRouter",
            "Gemini → Groq → OpenRouter",
            "OpenRouter → Groq → Gemini",
            "Groq → OpenRouter → Gemini"
    };
    private static final String[] ORDER_IDS = {
            "gemini,openrouter,groq",
            "openrouter,gemini,groq",
            "groq,gemini,openrouter",
            "gemini,groq,openrouter",
            "openrouter,groq,gemini",
            "groq,openrouter,gemini"
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF0C0E12);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(22), dp(20), dp(28));
        scroll.addView(root);
        setContentView(scroll);

        root.addView(text("Vision models", 25, Color.WHITE, true));
        root.addView(text("Image-input providers · pricing varies", 12, 0xFF9BA3AD, false),
                margin(0, 3, 0, 14));

        sectionTitle(root, "GEMINI");
        geminiKey = keyField(root, "Gemini API key", "gemini");
        geminiModel = spinner(root, GEMINI_LABELS);
        selectString(geminiModel, GEMINI_IDS,
                AiKeyVault.getModel(this, "gemini", "gemini-3.5-flash"));
        root.addView(text("3.5 Flash / Flash-Lite only", 10, 0xFF8D969F, false),
                margin(0, 3, 0, 0));
        addProviderTestControls(root, "gemini");

        divider(root);
        sectionTitle(root, "GROQ");
        groqKey = keyField(root, "Groq API key", "groq");
        groqModel = spinner(root, GROQ_LABELS);
        selectString(groqModel, GROQ_IDS,
                AiKeyVault.getModel(this, "groq", "qwen/qwen3.8-27b"));
        addProviderTestControls(root, "groq");

        divider(root);
        sectionTitle(root, "OPENROUTER · FREE VISION CATALOG");
        openRouterKey = keyField(root, "OpenRouter API key", "openrouter");
        openRouterModel = new Spinner(this);
        styleSpinner(openRouterModel);
        setOpenRouterAdapter(AiModelCatalog.defaults());
        root.addView(openRouterModel, margin(0, 6, 0, 0));
        addProviderTestControls(root, "openrouter");

        Button refresh = button("Refresh free model catalog", false);
        root.addView(refresh, margin(0, 7, 0, 0));
        refresh.setOnClickListener(v -> refreshCatalog());
        catalogStatus = text("Catalog includes image-input models with zero prompt and completion price.",
                10, 0xFF8D969F, false);
        root.addView(catalogStatus, margin(0, 5, 0, 0));

        divider(root);
        sectionTitle(root, "FALLBACK ORDER");
        providerOrder = spinner(root, ORDER_LABELS);
        selectString(providerOrder, ORDER_IDS,
                AiKeyVault.getModel(this, "provider_order", ORDER_IDS[0]));

        Button save = button("Save settings", true);
        root.addView(save, margin(0, 18, 0, 0));
        save.setOnClickListener(v -> saveSettings());

        Button close = button("Close", false);
        root.addView(close, margin(0, 7, 0, 0));
        close.setOnClickListener(v -> finish());

        String savedModel = AiKeyVault.getModel(this, "openrouter",
                "nvidia/nemotron-3.5-super-vl:free");
        selectOpenRouter(savedModel);
        refreshProviderStatus("openrouter");
        refreshCatalog();
    }

    private void refreshCatalog() {
        if (catalogStatus != null) catalogStatus.setText("Refreshing…");
        final String key = openRouterKey == null
                ? AiKeyVault.getKey(this, "openrouter")
                : openRouterKey.getText().toString().trim();
        new Thread(() -> {
            try {
                List<AiModelCatalog.Model> models =
                        AiModelCatalog.fetchFreeImageModels(key);
                runOnUiThread(() -> {
                    String selected = selectedOpenRouterId();
                    setOpenRouterAdapter(models);
                    selectOpenRouter(selected);
                    refreshProviderStatus("openrouter");
                    catalogStatus.setText("Updated · " + Math.max(0, models.size() - 1)
                            + " free image models");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (catalogStatus != null) {
                        catalogStatus.setText("Offline · showing saved catalog");
                    }
                });
            }
        }, "chesshelper-model-catalog").start();
    }

    private void setOpenRouterAdapter(List<AiModelCatalog.Model> models) {
        openRouterModels = models == null || models.isEmpty()
                ? AiModelCatalog.defaults() : new ArrayList<>(models);
        ArrayAdapter<AiModelCatalog.Model> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, openRouterModels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        openRouterModel.setAdapter(adapter);
    }

    private String selectedOpenRouterId() {
        Object selected = openRouterModel.getSelectedItem();
        return selected instanceof AiModelCatalog.Model
                ? ((AiModelCatalog.Model) selected).id
                : "nvidia/nemotron-3.5-super-vl:free";
    }

    private void selectOpenRouter(String id) {
        if (openRouterModel == null || openRouterModels == null) return;
        for (int i = 0; i < openRouterModels.size(); i++) {
            if (openRouterModels.get(i).id.equals(id)) {
                openRouterModel.setSelection(i);
                return;
            }
        }
        openRouterModel.setSelection(0);
    }

    private void saveSettings() {
        try {
            AiKeyVault.saveKey(this, "gemini", geminiKey.getText().toString());
            AiKeyVault.saveKey(this, "groq", groqKey.getText().toString());
            AiKeyVault.saveKey(this, "openrouter", openRouterKey.getText().toString());

            AiKeyVault.saveModel(this, "gemini",
                    GEMINI_IDS[geminiModel.getSelectedItemPosition()]);
            AiKeyVault.saveModel(this, "groq",
                    GROQ_IDS[groqModel.getSelectedItemPosition()]);
            AiKeyVault.saveModel(this, "openrouter", selectedOpenRouterId());
            AiKeyVault.saveModel(this, "provider_order",
                    ORDER_IDS[providerOrder.getSelectedItemPosition()]);

            refreshProviderStatus("gemini");
            refreshProviderStatus("groq");
            refreshProviderStatus("openrouter");
            Toast.makeText(this,
                    "Settings saved · test each changed key/model before scanning",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not save settings: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }


    private void addProviderTestControls(LinearLayout root, String provider) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        TextView status = text("", 10, 0xFF9BA59E, false);
        row.addView(status, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button test = button("Test model", false);
        row.addView(test, new LinearLayout.LayoutParams(dp(112), dp(38)));
        root.addView(row, margin(0, 7, 0, 0));

        if ("gemini".equals(provider)) {
            geminiTestStatus = status;
            geminiTestButton = test;
        } else if ("groq".equals(provider)) {
            groqTestStatus = status;
            groqTestButton = test;
        } else {
            openRouterTestStatus = status;
            openRouterTestButton = test;
        }
        test.setOnClickListener(v -> testProvider(provider));
        refreshProviderStatus(provider);
        Spinner watched = "gemini".equals(provider) ? geminiModel
                : "groq".equals(provider) ? groqModel : openRouterModel;
        watched.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent,
                                                 View view, int position, long id) {
                refreshProviderStatus(provider);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private String providerKey(String provider) {
        if ("gemini".equals(provider)) return geminiKey.getText().toString().trim();
        if ("groq".equals(provider)) return groqKey.getText().toString().trim();
        return openRouterKey.getText().toString().trim();
    }

    private String providerModel(String provider) {
        if ("gemini".equals(provider)) {
            return GEMINI_IDS[Math.max(0, geminiModel.getSelectedItemPosition())];
        }
        if ("groq".equals(provider)) {
            return GROQ_IDS[Math.max(0, groqModel.getSelectedItemPosition())];
        }
        return selectedOpenRouterId();
    }

    private TextView providerStatusView(String provider) {
        if ("gemini".equals(provider)) return geminiTestStatus;
        if ("groq".equals(provider)) return groqTestStatus;
        return openRouterTestStatus;
    }

    private Button providerTestButton(String provider) {
        if ("gemini".equals(provider)) return geminiTestButton;
        if ("groq".equals(provider)) return groqTestButton;
        return openRouterTestButton;
    }

    private void refreshProviderStatus(String provider) {
        TextView status = providerStatusView(provider);
        if (status == null) return;
        String model = providerModel(provider);
        if (AiKeyVault.isVisionProviderReady(this, provider, model)) {
            status.setText("Verified · key + image model passed");
            status.setTextColor(0xFF9BC9A9);
            return;
        }

        String key = providerKey(provider);
        String error = AiKeyVault.getVisionTestError(this, provider);
        if (!error.isEmpty() && key.equals(AiKeyVault.getKey(this, provider))
                && model.equals(AiKeyVault.getModel(this, provider, model))) {
            status.setText("Failed · " + (error.length() > 82 ? error.substring(0, 82) : error));
            status.setTextColor(0xFFE5A19B);
        } else {
            status.setText(key.isEmpty()
                    ? "API key missing"
                    : "Not verified · test this selected model");
            status.setTextColor(0xFFB9A68A);
        }
    }

    private void testProvider(String provider) {
        String key = providerKey(provider);
        String model = providerModel(provider);
        if (key.isEmpty()) {
            TextView status = providerStatusView(provider);
            if (status != null) {
                status.setText("Enter an API key first");
                status.setTextColor(0xFFE5A19B);
            }
            return;
        }

        Button test = providerTestButton(provider);
        TextView status = providerStatusView(provider);
        if (test != null) test.setEnabled(false);
        if (status != null) {
            status.setText("Testing key + image input…");
            status.setTextColor(0xFFB9C7D4);
        }

        try {
            AiKeyVault.saveKey(this, provider, key);
            AiKeyVault.saveModel(this, provider, model);
        } catch (Exception e) {
            if (test != null) test.setEnabled(true);
            if (status != null) {
                status.setText("Could not save key securely");
                status.setTextColor(0xFFE5A19B);
            }
            return;
        }

        new Thread(() -> {
            boolean passed = false;
            String error = "";
            try {
                VisionFallbackClient.testProvider(getApplicationContext(), provider, model, key);
                passed = true;
            } catch (Exception e) {
                error = e.getMessage() == null ? "Connection/model test failed" : e.getMessage();
                if (error.length() > 120) error = error.substring(0, 120);
            }

            AiKeyVault.markVisionProviderTest(
                    getApplicationContext(), provider, model, key, passed, error);
            final boolean result = passed;
            final String detail = error;
            runOnUiThread(() -> {
                if (test != null) test.setEnabled(true);
                refreshProviderStatus(provider);
                if (status != null && !result) {
                    status.setText("Failed · " + detail);
                    status.setTextColor(0xFFE5A19B);
                } else if (status != null) {
                    status.setText("Verified · selected vision model is responding");
                    status.setTextColor(0xFF9BC9A9);
                }
            });
        }, "chesshelper-api-test-" + provider).start();
    }

    private EditText keyField(LinearLayout root, String hint, String id) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(14);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xFF78818D);
        input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setPadding(dp(13), dp(8), dp(13), dp(8));
        input.setBackground(round(0xC91B2027, dp(13), 0x25FFFFFF));
        input.setText(AiKeyVault.getKey(this, id));
        root.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        return input;
    }

    private Spinner spinner(LinearLayout root, String[] values) {
        Spinner spinner = new Spinner(this);
        styleSpinner(spinner);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        root.addView(spinner, margin(0, 6, 0, 0));
        return spinner;
    }

    private void styleSpinner(Spinner spinner) {
        spinner.setBackground(round(0xC91B2027, dp(13), 0x25FFFFFF));
        spinner.setPadding(dp(10), dp(2), dp(10), dp(2));
        spinner.setPopupBackgroundDrawable(round(0xFF20252D, dp(12), 0x35FFFFFF));
    }

    private void selectString(Spinner spinner, String[] ids, String wanted) {
        for (int i = 0; i < ids.length; i++) {
            if (ids[i].equals(wanted)) {
                spinner.setSelection(i);
                return;
            }
        }
        spinner.setSelection(0);
    }

    private void sectionTitle(LinearLayout root, String value) {
        root.addView(text(value, 11, 0xFFB1BBB4, true), margin(0, 0, 0, 7));
    }

    private void divider(LinearLayout root) {
        View line = new View(this);
        line.setBackgroundColor(0x22FFFFFF);
        root.addView(line, margin(0, 16, 0, 14, 1));
    }

    private Button button(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTypeface(null, 1);
        button.setTextColor(primary ? 0xFF101418 : 0xFFE0E4E8);
        button.setBackground(round(primary ? 0xFFB5C3B9 : 0xC9222830,
                dp(15), primary ? 0x00FFFFFF : 0x30FFFFFF));
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, 1);
        return view;
    }

    private LinearLayout.LayoutParams margin(int left, int top, int right, int bottom) {
        return margin(left, top, right, bottom, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margin(int left, int top, int right, int bottom, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private GradientDrawable round(int color, int radius, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        if (strokeColor != 0) drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
