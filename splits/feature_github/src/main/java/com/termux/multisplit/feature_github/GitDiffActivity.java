package com.termux.multisplit.feature_github;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only diff viewer for working tree files and commits. */
public final class GitDiffActivity extends Activity {

    static final String EXTRA_ROOT = "root";
    static final String EXTRA_PATH = "path";
    static final String EXTRA_STAGED = "staged";
    static final String EXTRA_CAN_STAGED = "can_staged";
    static final String EXTRA_CAN_UNSTAGED = "can_unstaged";
    static final String EXTRA_UNTRACKED = "untracked";
    static final String EXTRA_COMMIT = "commit";
    static final String EXTRA_TITLE = "title";

    private static final int COLOR_BG = 0xFF0D1117;
    private static final int COLOR_BAR = 0xFF161B22;
    private static final int COLOR_TEXT = 0xFFF0F6FC;
    private static final int COLOR_MUTED = 0xFF8B949E;
    private static final int COLOR_BORDER = 0xFF30363D;
    private static final int COLOR_ACCENT = 0xFF58A6FF;
    private static final int COLOR_ADDED = 0xFF7EE787;
    private static final int COLOR_ADDED_BG = 0xFF102A1B;
    private static final int COLOR_DELETED = 0xFFFFA198;
    private static final int COLOR_DELETED_BG = 0xFF32161A;
    private static final int COLOR_FILE_HEADER = 0xFFD2A8FF;
    private static final int COLOR_HUNK = 0xFF79C0FF;
    private static final int COLOR_HUNK_BG = 0xFF14263A;
    private static final int MAX_LINES = 7000;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String root;
    private String path;
    private String commit;
    private String activityTitle;
    private boolean staged;
    private boolean canStaged;
    private boolean canUnstaged;
    private boolean untracked;
    private int generation;

    private TextView toggleView;
    private TextView subtitleView;
    private LinearLayout loadingView;
    private ScrollView diffScroll;
    private TextView diffView;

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

        root = getIntent().getStringExtra(EXTRA_ROOT);
        path = getIntent().getStringExtra(EXTRA_PATH);
        commit = getIntent().getStringExtra(EXTRA_COMMIT);
        activityTitle = getIntent().getStringExtra(EXTRA_TITLE);
        staged = getIntent().getBooleanExtra(EXTRA_STAGED, false);
        canStaged = getIntent().getBooleanExtra(EXTRA_CAN_STAGED, false);
        canUnstaged = getIntent().getBooleanExtra(EXTRA_CAN_UNSTAGED, false);
        untracked = getIntent().getBooleanExtra(EXTRA_UNTRACKED, false);

        if (root == null || (path == null && commit == null)) {
            finish();
            return;
        }
        buildUi();
        loadDiff();
    }

    private void buildUi() {
        LinearLayout rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(COLOR_BG);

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
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(this);
        String titleText = activityTitle;
        if (titleText == null || titleText.isEmpty()) {
            if (commit != null) {
                titleText = "Commit " + (commit.length() > 8 ? commit.substring(0, 8) : commit);
            } else {
                titleText = new java.io.File(path).getName();
                if (titleText.isEmpty()) titleText = path;
            }
        }
        title.setText(titleText);
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(17f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        topBar.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        toggleView = new TextView(this);
        toggleView.setTextColor(COLOR_ACCENT);
        toggleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        toggleView.setTypeface(Typeface.DEFAULT_BOLD);
        toggleView.setPadding(dp(10), dp(12), dp(10), dp(12));
        toggleView.setOnClickListener(v -> toggleStaged());
        topBar.addView(toggleView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        rootLayout.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));
        addDivider(rootLayout, COLOR_BORDER);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(COLOR_MUTED);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        subtitleView.setPadding(dp(14), dp(8), dp(14), dp(8));
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        subtitleView.setBackgroundColor(0xFF0A0E14);
        rootLayout.addView(subtitleView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addDivider(rootLayout, COLOR_BORDER);

        android.widget.FrameLayout host = new android.widget.FrameLayout(this);
        host.setBackgroundColor(COLOR_BG);

        loadingView = new LinearLayout(this);
        loadingView.setOrientation(LinearLayout.HORIZONTAL);
        loadingView.setGravity(Gravity.CENTER);
        ProgressBar progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(COLOR_ACCENT));
        }
        loadingView.addView(progress, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView loadingText = new TextView(this);
        loadingText.setText("Loading diff…");
        loadingText.setTextColor(COLOR_MUTED);
        loadingText.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        LinearLayout.LayoutParams loadingTextParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        loadingTextParams.setMarginStart(dp(10));
        loadingView.addView(loadingText, loadingTextParams);
        host.addView(loadingView, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

        diffScroll = new ScrollView(this);
        diffScroll.setBackgroundColor(COLOR_BG);
        diffScroll.setVisibility(View.GONE);
        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setBackgroundColor(COLOR_BG);
        horizontal.setFillViewport(true);
        diffView = new TextView(this);
        diffView.setTextColor(0xFFD0D7DE);
        diffView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        diffView.setTypeface(Typeface.MONOSPACE);
        diffView.setPadding(dp(12), dp(10), dp(14), dp(28));
        diffView.setLineSpacing(0f, 1.12f);
        horizontal.addView(diffView, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        diffScroll.addView(horizontal, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        host.addView(diffScroll, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));

        rootLayout.addView(host, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(rootLayout);
        updateChrome();
    }

    private void addDivider(LinearLayout parent, int color) {
        View divider = new View(this);
        divider.setBackgroundColor(color);
        parent.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
    }

    private void updateChrome() {
        if (commit != null) {
            toggleView.setVisibility(View.GONE);
            String shortHash = commit.length() > 8 ? commit.substring(0, 8) : commit;
            subtitleView.setText("commit " + shortHash);
            return;
        }
        if (canStaged && canUnstaged) {
            toggleView.setVisibility(View.VISIBLE);
            toggleView.setText(staged ? "SHOW UNSTAGED" : "SHOW STAGED");
            subtitleView.setText(path + "  •  " + (staged ? "staged" : "unstaged"));
        } else if (canStaged) {
            toggleView.setVisibility(View.GONE);
            subtitleView.setText(path + "  •  staged");
        } else {
            toggleView.setVisibility(View.GONE);
            subtitleView.setText(path + "  •  unstaged");
        }
    }

    private void toggleStaged() {
        staged = !staged;
        updateChrome();
        loadDiff();
    }

    private void loadDiff() {
        final int token = ++generation;
        loadingView.setVisibility(View.VISIBLE);
        diffScroll.setVisibility(View.GONE);
        final String currentRoot = root;
        final String currentPath = path;
        final String currentCommit = commit;
        final boolean useStaged = staged;
        executor.execute(() -> {
            String text;
            if (currentCommit != null) {
                text = GitService.commitDiff(currentRoot, currentCommit, null);
            } else if (!useStaged && untracked) {
                text = GitService.previewUntracked(currentRoot, currentPath);
            } else {
                GitService.StatusItem item = new GitService.StatusItem();
                item.path = currentPath;
                item.x = useStaged ? 'M' : ' ';
                item.y = useStaged ? ' ' : 'M';
                text = GitService.fileDiff(currentRoot, item, useStaged);
            }
            final String result = text == null ? "" : text;
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || token != generation) return;
                loadingView.setVisibility(View.GONE);
                diffScroll.setVisibility(View.VISIBLE);
                diffView.setText(styledDiff(result));
            });
        });
    }

    private CharSequence styledDiff(String text) {
        SpannableStringBuilder builder = new SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        int count = Math.min(lines.length, MAX_LINES);
        boolean inCommitHeader = false;
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            int start = builder.length();
            builder.append(line);
            int end = builder.length();

            int fg = 0xFFD0D7DE;
            int bg = 0;
            boolean bold = false;

            if (line.startsWith("commit ")) {
                inCommitHeader = true;
                fg = COLOR_HUNK;
                bold = true;
            } else if (line.startsWith("diff --git") || line.startsWith("diff --cc")
                    || line.startsWith("diff --combined")) {
                inCommitHeader = false;
                fg = COLOR_FILE_HEADER;
                bold = true;
            } else if (line.startsWith("@@")) {
                fg = COLOR_HUNK;
                bg = COLOR_HUNK_BG;
                bold = true;
            } else if (line.startsWith("+++") || line.startsWith("---")) {
                fg = COLOR_FILE_HEADER;
            } else if (line.startsWith("+")) {
                fg = COLOR_ADDED;
                bg = COLOR_ADDED_BG;
            } else if (line.startsWith("-")) {
                fg = COLOR_DELETED;
                bg = COLOR_DELETED_BG;
            } else if (inCommitHeader) {
                if (line.startsWith("Author:") || line.startsWith("AuthorDate:")
                        || line.startsWith("Commit:") || line.startsWith("CommitDate:")
                        || line.startsWith("Date:")) {
                    fg = COLOR_MUTED;
                } else if (line.startsWith("    ")) {
                    fg = COLOR_TEXT;
                }
            } else if (line.startsWith("index ") || line.startsWith("new file")
                    || line.startsWith("deleted file") || line.startsWith("old mode")
                    || line.startsWith("new mode") || line.startsWith("similarity")
                    || line.startsWith("rename ") || line.startsWith("Binary files")) {
                fg = COLOR_MUTED;
            } else if (line.startsWith("\\ No newline")) {
                fg = COLOR_MUTED;
            }

            if (end > start) {
                builder.setSpan(new ForegroundColorSpan(fg), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (bg != 0) {
                    builder.setSpan(new BackgroundColorSpan(bg), start, end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (bold) {
                    builder.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            if (i < count - 1) builder.append('\n');
        }
        if (lines.length > MAX_LINES) {
            builder.append("\n\n… diff truncated at ").append(String.valueOf(MAX_LINES))
                    .append(" lines …");
        }
        return builder;
    }

    @Override
    protected void onDestroy() {
        generation++;
        executor.shutdownNow();
        super.onDestroy();
    }
}
