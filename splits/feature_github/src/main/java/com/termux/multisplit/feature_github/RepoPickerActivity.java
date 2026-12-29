package com.termux.multisplit.feature_github;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Dark folder browser for selecting a repository or clone destination. */
public final class RepoPickerActivity extends Activity {

    static final String EXTRA_START = "start";
    static final String EXTRA_RESULT = "folder_path";

    private static final int COLOR_BG = 0xFF0D1117;
    private static final int COLOR_BAR = 0xFF161B22;
    private static final int COLOR_SURFACE = 0xFF161B22;
    private static final int COLOR_TEXT = 0xFFF0F6FC;
    private static final int COLOR_MUTED = 0xFF8B949E;
    private static final int COLOR_BORDER = 0xFF30363D;
    private static final int COLOR_ACCENT = 0xFF58A6FF;
    private static final int COLOR_GREEN = 0xFF3FB950;

    private File currentDir;
    private TextView pathView;
    private TextView repoHint;
    private TextView hiddenToggle;
    private ListView listView;
    private final List<File> folders = new ArrayList<>();
    private boolean showHidden = false;
    private FolderAdapter adapter;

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

        String startValue = getIntent().getStringExtra(EXTRA_START);
        File start = startValue == null ? new File(TermuxShell.TERMUX_HOME) : new File(startValue);
        currentDir = start.isDirectory() ? start : new File(TermuxShell.TERMUX_HOME);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(COLOR_BAR);
        topBar.setPadding(dp(4), 0, dp(8), 0);

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_gh_back);
        back.setColorFilter(COLOR_TEXT);
        back.setBackground(null);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Cancel");
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(this);
        title.setText("Choose folder");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(19f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        hiddenToggle = new TextView(this);
        hiddenToggle.setText("SHOW HIDDEN");
        hiddenToggle.setTextColor(COLOR_MUTED);
        hiddenToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        hiddenToggle.setTypeface(Typeface.DEFAULT_BOLD);
        hiddenToggle.setPadding(dp(10), dp(12), dp(10), dp(12));
        hiddenToggle.setOnClickListener(v -> {
            showHidden = !showHidden;
            refresh();
        });
        topBar.addView(hiddenToggle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));
        addDivider(root, COLOR_BORDER);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(10), dp(16), dp(10));
        header.setBackgroundColor(COLOR_BG);

        pathView = new TextView(this);
        pathView.setTextColor(COLOR_TEXT);
        pathView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        pathView.setTypeface(Typeface.MONOSPACE);
        pathView.setTextIsSelectable(true);
        header.addView(pathView);

        repoHint = new TextView(this);
        repoHint.setTextColor(COLOR_GREEN);
        repoHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(3);
        header.addView(repoHint, hintParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionParams.topMargin = dp(10);
        header.addView(actions, actionParams);

        TextView up = makeButton("Up");
        up.setOnClickListener(v -> {
            File parent = currentDir.getParentFile();
            if (parent != null && parent.isDirectory()) {
                currentDir = parent;
                refresh();
            }
        });
        actions.addView(up, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView use = makeButton("USE THIS FOLDER");
        use.setTextColor(COLOR_ACCENT);
        use.setOnClickListener(v -> {
            Intent result = new Intent();
            result.putExtra(EXTRA_RESULT, currentDir.getAbsolutePath());
            setResult(RESULT_OK, result);
            finish();
        });
        LinearLayout.LayoutParams useParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f);
        useParams.setMarginStart(dp(10));
        actions.addView(use, useParams);
        root.addView(header);
        addDivider(root, COLOR_BORDER);

        listView = new ListView(this);
        listView.setBackgroundColor(COLOR_BG);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(dp(10), dp(8), dp(10), dp(16));
        listView.setClipToPadding(false);
        adapter = new FolderAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < folders.size()) {
                currentDir = folders.get(position);
                refresh();
            }
        });
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        refresh();
    }

    private void refresh() {
        pathView.setText(currentDir.getAbsolutePath());
        boolean isRepo = new File(currentDir, ".git").exists();
        if (isRepo) {
            repoHint.setText("Git repository detected here");
            repoHint.setVisibility(View.VISIBLE);
        } else {
            repoHint.setVisibility(View.GONE);
        }
        hiddenToggle.setText(showHidden ? "HIDE HIDDEN" : "SHOW HIDDEN");
        hiddenToggle.setTextColor(showHidden ? COLOR_ACCENT : COLOR_MUTED);

        folders.clear();
        File[] children = currentDir.listFiles();
        if (children != null) {
            Arrays.sort(children, Comparator
                    .comparing((File f) -> f.isDirectory() ? 0 : 1)
                    .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            for (File child : children) {
                if (!child.isDirectory()) continue;
                String name = child.getName();
                if (!showHidden && name.startsWith(".")) continue;
                folders.add(child);
            }
        }
        adapter.notifyDataSetChanged();
        if (folders.isEmpty()) {
            listView.setEmptyView(null);
        }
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
        button.setAllCaps(true);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        button.setTextColor(COLOR_TEXT);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(COLOR_SURFACE);
        shape.setCornerRadius(dp(10));
        shape.setStroke(dp(1), COLOR_BORDER);
        button.setBackground(shape);
        return button;
    }

    private final class FolderAdapter extends ArrayAdapter<File> {
        FolderAdapter() {
            super(RepoPickerActivity.this, 0, folders);
        }

        @Override
        public int getCount() {
            return folders.size();
        }

        @Override
        public File getItem(int position) {
            return folders.get(position);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(RepoPickerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(11), dp(12), dp(11));

                android.widget.ImageView icon = new android.widget.ImageView(RepoPickerActivity.this);
                icon.setImageResource(R.drawable.ic_gh_repo);
                icon.setColorFilter(COLOR_ACCENT);
                row.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

                LinearLayout textColumn = new LinearLayout(RepoPickerActivity.this);
                textColumn.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                textParams.setMarginStart(dp(12));
                row.addView(textColumn, textParams);

                TextView name = new TextView(RepoPickerActivity.this);
                name.setTextColor(COLOR_TEXT);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15f));
                name.setTag("name");
                textColumn.addView(name);

                TextView sub = new TextView(RepoPickerActivity.this);
                sub.setTextColor(COLOR_MUTED);
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
                sub.setTag("sub");
                textColumn.addView(sub);
            }
            File folder = getItem(position);
            TextView name = row.findViewWithTag("name");
            TextView sub = row.findViewWithTag("sub");
            name.setText(folder.getName());
            boolean repo = new File(folder, ".git").exists();
            sub.setText(repo ? "Git repository" : "Folder");
            sub.setTextColor(repo ? COLOR_GREEN : COLOR_MUTED);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(COLOR_SURFACE);
            bg.setCornerRadius(dp(12));
            bg.setStroke(dp(1), COLOR_BORDER);
            row.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            row.setLayoutParams(lp);
            return row;
        }
    }
}
