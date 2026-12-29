package com.termux.multisplit.feature_github;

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
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Built-in plain-text editor for files inside the selected Git repository. */
public final class GitEditorActivity extends Activity {

    static final String EXTRA_ROOT = "root";
    static final String EXTRA_PATH = "path";

    private static final int COLOR_BG = 0xFF0D1117;
    private static final int COLOR_BAR = 0xFF161B22;
    private static final int COLOR_EDITOR_BG = 0xFF0B0F14;
    private static final int COLOR_EDITOR_TEXT = 0xFFE6EDF3;
    private static final int COLOR_TEXT = 0xFFF0F6FC;
    private static final int COLOR_MUTED = 0xFF8B949E;
    private static final int COLOR_ACCENT = 0xFF58A6FF;
    private static final int COLOR_WARNING = 0xFFD29922;
    private static final int COLOR_BORDER = 0xFF30363D;
    private static final int MAX_FILE_BYTES = 2 * 1024 * 1024;

    private File rootDir;
    private File file;
    private EditText editor;
    private TextView subtitleView;
    private String loadedText = "";
    private boolean dirty;
    private boolean loading = true;
    private boolean hadBom;
    private String lineEnding = "\n";

    private static final float UI_SCALE = 0.9f;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density * UI_SCALE);
    }

    private float sp(float value) {
        return value * UI_SCALE;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        String root = getIntent().getStringExtra(EXTRA_ROOT);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (root == null || path == null || path.isEmpty()) {
            Toast.makeText(this, "No file specified", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        rootDir = new File(root);
        file = new File(path);
        if (!isInsideRoot()) {
            showError("Invalid path", "The selected file is outside the repository.");
            return;
        }
        if (file.exists() && (file.isDirectory() || !file.isFile())) {
            showError("Not a file", "The selected path is not a regular file.");
            return;
        }
        if (file.exists() && file.length() > MAX_FILE_BYTES) {
            showError("File too large", "The editor supports text files up to 2 MB. This file is "
                    + file.length() + " bytes.");
            return;
        }

        setContentView(buildUi());
        loadFile();
    }

    private boolean isInsideRoot() {
        try {
            String rootPath = rootDir.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            return filePath.startsWith(rootPath + File.separator);
        } catch (IOException e) {
            return false;
        }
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
        back.setImageResource(R.drawable.ic_gh_back);
        back.setColorFilter(COLOR_TEXT);
        back.setBackground(null);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> handleBack());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(this);
        title.setText(file.getName());
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(17f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        toolbar.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView save = new TextView(this);
        save.setText("SAVE");
        save.setTextColor(COLOR_ACCENT);
        save.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        save.setTypeface(Typeface.DEFAULT_BOLD);
        save.setLetterSpacing(0.08f);
        save.setPadding(dp(14), dp(12), dp(14), dp(12));
        save.setOnClickListener(v -> saveFile());
        toolbar.addView(save, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(toolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));
        addDivider(root, COLOR_BORDER);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(COLOR_MUTED);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        subtitleView.setPadding(dp(14), dp(8), dp(14), dp(8));
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        subtitleView.setBackgroundColor(0xFF0A0E14);
        root.addView(subtitleView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addDivider(root, COLOR_BORDER);

        editor = new EditText(this);
        editor.setBackground(null);
        editor.setBackgroundColor(COLOR_EDITOR_BG);
        editor.setTextColor(COLOR_EDITOR_TEXT);
        editor.setHintTextColor(COLOR_MUTED);
        editor.setHint("Start typing…");
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setHorizontallyScrolling(false);
        editor.setLineSpacing(0f, 1.15f);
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

    private void addDivider(LinearLayout parent, int color) {
        View divider = new View(this);
        divider.setBackgroundColor(color);
        parent.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
    }

    private String relativePath() {
        try {
            String rootPath = rootDir.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (filePath.startsWith(rootPath + File.separator)) {
                return filePath.substring(rootPath.length() + 1);
            }
        } catch (IOException ignored) {
        }
        return file.getAbsolutePath();
    }

    private void updateSubtitle() {
        String text = relativePath();
        if (dirty) text += "  •  Modified";
        else if (!file.exists()) text += "  •  New file";
        else text += "  •  Saved";
        subtitleView.setText(text);
        subtitleView.setTextColor(dirty ? COLOR_WARNING : COLOR_MUTED);
    }

    private void loadFile() {
        if (file.exists()) {
            try (FileInputStream in = new FileInputStream(file)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                byte[] bytes = out.toByteArray();
                for (int i = 0; i < Math.min(bytes.length, 8192); i++) {
                    if (bytes[i] == 0) {
                        showError("Not a text file", "This file contains binary data and cannot be edited as text.");
                        return;
                    }
                }
                String decoded = GitService.decodeUtf8Strict(bytes);
                if (decoded == null) {
                    showError("Not a text file", "This file is not valid UTF-8 text.");
                    return;
                }
                if (decoded.startsWith("\uFEFF")) {
                    hadBom = true;
                    decoded = decoded.substring(1);
                }
                boolean hasCrlf = decoded.contains("\r\n");
                boolean hasLoneLf = hasLoneLf(decoded);
                boolean hasLoneCr = hasLoneCr(decoded);
                if (hasCrlf && !hasLoneLf && !hasLoneCr) {
                    lineEnding = "\r\n";
                } else {
                    lineEnding = "\n";
                }
                String normalized = decoded.replace("\r\n", "\n").replace('\r', '\n');
                loadedText = normalized;
            } catch (IOException e) {
                showError("Could not read file", e.getMessage() == null ? e.toString() : e.getMessage());
                return;
            }
        }
        loading = true;
        editor.setText(loadedText);
        editor.setSelection(editor.getText().length());
        loading = false;
        dirty = false;
        updateSubtitle();
    }

    private static boolean hasLoneLf(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n' && (i == 0 || text.charAt(i - 1) != '\r')) return true;
        }
        return false;
    }

    private static boolean hasLoneCr(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\r' && (i + 1 >= text.length() || text.charAt(i + 1) != '\n')) return true;
        }
        return false;
    }

    private void saveFile() {
        String text = editor.getText().toString();
        if (lineEnding.equals("\r\n")) {
            text = text.replace("\n", "\r\n");
        }
        if (hadBom) {
            text = "\uFEFF" + text;
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            Toast.makeText(this, "Could not create parent folder", Toast.LENGTH_LONG).show();
            return;
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
            loadedText = editor.getText().toString();
            dirty = false;
            updateSubtitle();
            Toast.makeText(this, "Saved " + file.getName(), Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            showError("Could not save file", e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private void handleBack() {
        if (dirty && !loadedText.equals(editor.getText().toString())) {
            new AlertDialog.Builder(this)
                    .setTitle("Discard changes?")
                    .setMessage("Your unsaved edits to " + file.getName() + " will be lost.")
                    .setPositiveButton("Discard", (d, w) -> finish())
                    .setNegativeButton("Keep editing", null)
                    .show();
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void showError(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Close", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }
}
