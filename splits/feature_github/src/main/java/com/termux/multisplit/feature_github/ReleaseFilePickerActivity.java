package com.termux.multisplit.feature_github;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Dark multi-select file browser for choosing release assets from a repository. */
public final class ReleaseFilePickerActivity extends Activity {

    static final String EXTRA_ROOT = "root";
    static final String EXTRA_START = "start";
    static final String EXTRA_RESULT_FILES = "files";

    private static final int COLOR_BG = 0xFF0D1117;
    private static final int COLOR_BAR = 0xFF161B22;
    private static final int COLOR_SURFACE = 0xFF161B22;
    private static final int COLOR_TEXT = 0xFFF0F6FC;
    private static final int COLOR_MUTED = 0xFF8B949E;
    private static final int COLOR_BORDER = 0xFF30363D;
    private static final int COLOR_ACCENT = 0xFF58A6FF;
    private static final int COLOR_GREEN = 0xFF3FB950;

    private File rootDir;
    private File currentDir;
    private boolean showHidden = false;
    private TextView pathView;
    private TextView selectionView;
    private TextView hiddenToggle;
    private TextView addButton;
    private final List<File> entries = new ArrayList<>();
    private final Map<String, File> selected = new LinkedHashMap<>();
    private FileAdapter adapter;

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

        String rootValue = getIntent().getStringExtra(EXTRA_ROOT);
        File root = new File(rootValue == null ? TermuxShell.TERMUX_HOME : rootValue);
        if (!root.isDirectory()) root = new File(TermuxShell.TERMUX_HOME);
        rootDir = canonical(root);
        String startValue = getIntent().getStringExtra(EXTRA_START);
        File start = startValue == null ? rootDir : canonical(new File(startValue));
        currentDir = isInsideRoot(start) && start.isDirectory() ? start : rootDir;

        LinearLayout rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(COLOR_BG);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(COLOR_BAR);
        topBar.setPadding(dp(4), 0, dp(6), 0);

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_gh_back);
        back.setColorFilter(COLOR_TEXT);
        back.setBackground(null);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setContentDescription("Cancel");
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView title = new TextView(this);
        title.setText("Select release files");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(17f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMarginStart(dp(4));
        topBar.addView(title, titleParams);

        hiddenToggle = new TextView(this);
        hiddenToggle.setText("HIDDEN");
        hiddenToggle.setTextColor(COLOR_MUTED);
        hiddenToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
        hiddenToggle.setTypeface(Typeface.DEFAULT_BOLD);
        hiddenToggle.setPadding(dp(8), dp(10), dp(8), dp(10));
        hiddenToggle.setOnClickListener(v -> {
            showHidden = !showHidden;
            refresh();
        });
        topBar.addView(hiddenToggle);
        rootLayout.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        addDivider(rootLayout, COLOR_BORDER);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.setBackgroundColor(COLOR_BG);

        pathView = new TextView(this);
        pathView.setTextColor(COLOR_TEXT);
        pathView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        pathView.setTypeface(Typeface.MONOSPACE);
        pathView.setSingleLine(true);
        pathView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        header.addView(pathView);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams arParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        arParams.topMargin = dp(7);
        header.addView(actionRow, arParams);

        selectionView = new TextView(this);
        selectionView.setTextColor(COLOR_GREEN);
        selectionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        selectionView.setSingleLine(true);
        actionRow.addView(selectionView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView up = makeButton("UP");
        up.setOnClickListener(v -> {
            File parent = currentDir.getParentFile();
            if (parent != null && isInsideRoot(parent)) {
                currentDir = parent;
                refresh();
            }
        });
        actionRow.addView(up, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        addButton = makeButton("ADD FILES");
        addButton.setTextColor(COLOR_ACCENT);
        addButton.setOnClickListener(v -> finishWithSelection());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addParams.setMarginStart(dp(7));
        actionRow.addView(addButton, addParams);
        rootLayout.addView(header);
        addDivider(rootLayout, COLOR_BORDER);

        ListView listView = new ListView(this);
        listView.setBackgroundColor(COLOR_BG);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(dp(9), dp(7), dp(9), dp(14));
        listView.setClipToPadding(false);
        adapter = new FileAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= entries.size()) return;
            File entry = entries.get(position);
            if (entry.isDirectory()) {
                currentDir = entry;
                refresh();
            } else {
                String key = key(entry);
                if (selected.containsKey(key)) selected.remove(key);
                else selected.put(key, entry);
                refreshSelection();
                adapter.notifyDataSetChanged();
            }
        });
        rootLayout.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(rootLayout);
        refresh();
    }

    private File canonical(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException e) {
            return file.getAbsoluteFile();
        }
    }

    private String key(File file) {
        return canonical(file).getAbsolutePath();
    }

    private boolean isInsideRoot(File file) {
        if (rootDir == null || file == null) return false;
        String rootPath = rootDir.getAbsolutePath();
        String path = canonical(file).getAbsolutePath();
        return path.equals(rootPath) || path.startsWith(rootPath + File.separator);
    }

    private String relativePath(File file) {
        String rootPath = rootDir.getAbsolutePath();
        String path = canonical(file).getAbsolutePath();
        if (path.equals(rootPath)) return "/";
        if (path.startsWith(rootPath + File.separator)) {
            return "/" + path.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
        }
        return path;
    }

    private void refresh() {
        pathView.setText(relativePath(currentDir));
        hiddenToggle.setText(showHidden ? "HIDE HIDDEN" : "SHOW HIDDEN");
        hiddenToggle.setTextColor(showHidden ? COLOR_ACCENT : COLOR_MUTED);

        entries.clear();
        File[] children = currentDir.listFiles();
        if (children != null) {
            Arrays.sort(children, Comparator
                    .comparing((File f) -> f.isDirectory() ? 0 : 1)
                    .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            for (File child : children) {
                String name = child.getName();
                if (name.equals(".git")) continue;
                if (!showHidden && name.startsWith(".")) continue;
                entries.add(child);
            }
        }
        refreshSelection();
        adapter.notifyDataSetChanged();
    }

    private void refreshSelection() {
        int count = selected.size();
        selectionView.setText(count == 0
                ? "Tap files to select them across folders"
                : count + (count == 1 ? " file selected" : " files selected"));
        addButton.setText(count == 0 ? "ADD FILES" : "ADD (" + count + ")");
        addButton.setAlpha(count == 0 ? 0.42f : 1f);
    }

    private void finishWithSelection() {
        if (selected.isEmpty()) {
            Toast.makeText(this, "Select at least one file", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent result = new Intent();
        result.putStringArrayListExtra(EXTRA_RESULT_FILES,
                new ArrayList<>(selected.keySet()));
        setResult(RESULT_OK, result);
        finish();
    }

    private static void addDivider(LinearLayout parent, int color) {
        View divider = new View(parent.getContext());
        divider.setBackgroundColor(color);
        parent.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, Math.round(parent.getResources().getDisplayMetrics().density))));
    }

    private TextView makeButton(String text) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        button.setTextColor(COLOR_TEXT);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setLetterSpacing(0.03f);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setPadding(dp(9), dp(6), dp(9), dp(6));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(COLOR_SURFACE);
        shape.setCornerRadius(dp(8));
        shape.setStroke(dp(1), COLOR_BORDER);
        button.setBackground(shape);
        return button;
    }

    private GradientDrawable rounded(int fill, int radius, int strokeColor, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, strokeColor);
        return drawable;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.1f GB", mb / 1024.0);
    }

    private final class FileAdapter extends ArrayAdapter<File> {
        FileAdapter() {
            super(ReleaseFilePickerActivity.this, 0, entries);
        }

        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public File getItem(int position) {
            return entries.get(position);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(ReleaseFilePickerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(11), dp(8), dp(10), dp(8));

                CheckBox check = new CheckBox(ReleaseFilePickerActivity.this);
                check.setTag("check");
                check.setClickable(false);
                check.setFocusable(false);
                check.setPadding(0, 0, 0, 0);
                check.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
                row.addView(check, new LinearLayout.LayoutParams(dp(30), dp(30)));

                ImageView icon = new ImageView(ReleaseFilePickerActivity.this);
                icon.setTag("icon");
                row.addView(icon, new LinearLayout.LayoutParams(dp(19), dp(19)));

                LinearLayout textColumn = new LinearLayout(ReleaseFilePickerActivity.this);
                textColumn.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                textParams.setMarginStart(dp(9));
                row.addView(textColumn, textParams);

                TextView name = new TextView(ReleaseFilePickerActivity.this);
                name.setTextColor(COLOR_TEXT);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
                name.setTypeface(Typeface.DEFAULT_BOLD);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                name.setTag("name");
                textColumn.addView(name);

                TextView sub = new TextView(ReleaseFilePickerActivity.this);
                sub.setTextColor(COLOR_MUTED);
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
                sub.setSingleLine(true);
                sub.setTag("sub");
                textColumn.addView(sub);

                ImageView chevron = new ImageView(ReleaseFilePickerActivity.this);
                chevron.setImageResource(R.drawable.ic_gh_chevron);
                chevron.setColorFilter(COLOR_MUTED);
                chevron.setTag("chevron");
                row.addView(chevron, new LinearLayout.LayoutParams(dp(18), dp(18)));
            }

            File entry = getItem(position);
            boolean directory = entry.isDirectory();
            CheckBox check = row.findViewWithTag("check");
            ImageView icon = row.findViewWithTag("icon");
            ImageView chevron = row.findViewWithTag("chevron");
            TextView name = row.findViewWithTag("name");
            TextView sub = row.findViewWithTag("sub");

            check.setVisibility(directory ? View.GONE : View.VISIBLE);
            check.setChecked(!directory && selected.containsKey(key(entry)));
            if (directory) {
                icon.setImageResource(R.drawable.ic_gh_repo);
                icon.setColorFilter(COLOR_ACCENT);
                chevron.setVisibility(View.VISIBLE);
            } else {
                icon.setImageResource(R.drawable.ic_gh_file);
                icon.setColorFilter(selected.containsKey(key(entry)) ? COLOR_GREEN : COLOR_MUTED);
                chevron.setVisibility(View.GONE);
            }
            name.setText(entry.getName());
            sub.setText(directory ? "Folder" : formatSize(entry.length()));

            row.setBackground(rounded(COLOR_SURFACE, dp(11), COLOR_BORDER, dp(1)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(7);
            row.setLayoutParams(lp);
            return row;
        }
    }
}
