package com.termux.multisplit.feature_file_manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Built-in text viewer/editor for the File Manager split. */
public final class TextEditorActivity extends Activity {
    static final String EXTRA_PATH = "path";

    private static final int COLOR_BG = 0xFF000000;
    private static final int COLOR_BAR = 0xFF121212;
    private static final int COLOR_TEXT = 0xFFF5F5F7;
    private static final int COLOR_MUTED = 0xFF9CA3AF;
    private static final int COLOR_ACCENT = 0xFF38BDF8;
    private static final int MAX_FILE_BYTES = 2 * 1024 * 1024;

    private File file;
    private EditText editor;
    private TextView titleView;
    private TextView subtitleView;
    private TextView saveButton;
    private boolean dirty = false;
    private boolean loading = true;
    private String loadedText = "";

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || path.isEmpty()) {
            Toast.makeText(this, "No file specified", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        file = new File(path);
        if (!file.exists() || file.isDirectory()) {
            Toast.makeText(this, "File not found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (file.length() > MAX_FILE_BYTES) {
            showError("File too large", "This file is " + FileUtils.formatSize(file.length())
                    + ". The editor supports files up to " + FileUtils.formatSize(MAX_FILE_BYTES) + ".");
            return;
        }
        if (FileUtils.looksBinary(file)) {
            showError("Not a text file", "This file contains binary data and cannot be edited as text.");
            return;
        }

        setContentView(buildUi());
        loadFile();
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(COLOR_BAR);
        toolbar.setPadding(dp(4), 0, dp(8), 0);

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_file_back);
        back.setColorFilter(COLOR_TEXT);
        back.setBackground(null);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> handleBack());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        titleView = new TextView(this);
        titleView.setText(file.getName());
        titleView.setTextColor(COLOR_TEXT);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        toolbar.addView(titleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        saveButton = new TextView(this);
        saveButton.setText("SAVE");
        saveButton.setTextColor(COLOR_ACCENT);
        saveButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        saveButton.setTypeface(Typeface.DEFAULT_BOLD);
        saveButton.setLetterSpacing(0.08f);
        saveButton.setPadding(dp(14), dp(12), dp(14), dp(12));
        saveButton.setOnClickListener(v -> saveFile(false));
        toolbar.addView(saveButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(toolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));
        addDivider(root);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(COLOR_MUTED);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        subtitleView.setPadding(dp(14), dp(8), dp(14), dp(8));
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        subtitleView.setBackgroundColor(0xFF0A0A0A);
        root.addView(subtitleView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addDivider(root);

        editor = new EditText(this);
        editor.setBackground(null);
        editor.setBackgroundColor(COLOR_BG);
        editor.setTextColor(0xFFF1F5F9);
        editor.setHintTextColor(COLOR_MUTED);
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setHorizontallyScrolling(false);
        editor.setLineSpacing(0f, 1.18f);
        editor.setPadding(dp(14), dp(12), dp(14), dp(24));
        editor.setSaveEnabled(false);
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!loading) {
                    dirty = !s.toString().equals(loadedText);
                    updateSubtitle();
                }
            }
        });
        root.addView(editor, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xFF262626);
        return v;
    }

    private void addDivider(LinearLayout parent) {
        parent.addView(divider(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
    }

    private void loadFile() {
        loading = true;
        try {
            String text = FileUtils.readText(file, MAX_FILE_BYTES);
            loadedText = text;
            editor.setText(text);
            editor.setSelection(0);
            dirty = false;
        } catch (IOException e) {
            loading = false;
            showError("Unable to open file", e.getMessage() == null ? "Read failed" : e.getMessage());
            return;
        }
        loading = false;
        updateSubtitle();
    }

    private void updateSubtitle() {
        String state = file.canWrite() ? "editable" : "read-only";
        subtitleView.setText(file.getAbsolutePath() + "  •  " + FileUtils.formatSize(file.length())
                + "  •  " + state + (dirty ? "  •  modified" : ""));
        saveButton.setAlpha(dirty ? 1f : 0.45f);
    }

    private boolean saveFile(boolean closeAfter) {
        if (!dirty && !closeAfter) {
            return true;
        }
        byte[] bytes = editor.getText().toString().getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(bytes);
        } catch (IOException e) {
            new AlertDialog.Builder(this)
                    .setTitle("Save failed")
                    .setMessage(e.getMessage() == null ? "Unable to write file" : e.getMessage())
                    .setPositiveButton("OK", null)
                    .show();
            return false;
        }
        loadedText = editor.getText().toString();
        dirty = false;
        updateSubtitle();
        Toast.makeText(this, "Saved " + file.getName(), Toast.LENGTH_SHORT).show();
        if (closeAfter) {
            finish();
        }
        return true;
    }

    private void handleBack() {
        if (!dirty) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Unsaved changes")
                .setMessage("Save changes to " + file.getName() + "?")
                .setPositiveButton("Save", (dialog, which) -> saveFile(true))
                .setNegativeButton("Discard", (dialog, which) -> finish())
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void showError(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish())
                .show();
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }
}
