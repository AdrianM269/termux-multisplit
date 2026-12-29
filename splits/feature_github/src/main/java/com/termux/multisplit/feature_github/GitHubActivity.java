package com.termux.multisplit.feature_github;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** GitHub workspace split backed by the Termux gh and git CLIs. */
public final class GitHubActivity extends Activity {

    private static final int TAB_CHANGES = 0;
    private static final int TAB_HISTORY = 1;
    private static final int TAB_GITHUB = 2;
    private static final int TAB_RELEASES = 3;
    private static final int TAB_FILES = 4;
    private static final String[] TAB_NAMES = {"Changes", "History", "GitHub", "Releases", "Files"};

    private static final int REQUEST_PICK_REPO = 4201;
    private static final int REQUEST_PICK_CLONE_PARENT = 4202;
    private static final int REQUEST_EDIT_FILE = 4203;
    private static final int REQUEST_PICK_RELEASE_REPO_FILES = 4204;
    private static final int REQUEST_PICK_RELEASE_DEVICE_FILES = 4205;

    private static final String PREFS = "github_prefs";
    private static final String KEY_LAST_REPO = "last_repo";
    private static final String KEY_RECENT = "recent_repos";

    private static final int COLOR_BG = 0xFF0D1117;
    private static final int COLOR_BAR = 0xFF010409;
    private static final int COLOR_SURFACE = 0xFF161B22;
    private static final int COLOR_SURFACE_2 = 0xFF21262D;
    private static final int COLOR_EDITOR_BG = 0xFF0B0F14;
    private static final int COLOR_TEXT = 0xFFF0F6FC;
    private static final int COLOR_MUTED = 0xFF8B949E;
    private static final int COLOR_ACCENT = 0xFF58A6FF;
    private static final int COLOR_GREEN = 0xFF3FB950;
    private static final int COLOR_RED = 0xFFF85149;
    private static final int COLOR_WARNING = 0xFFD29922;
    private static final int COLOR_PURPLE = 0xFFD2A8FF;
    private static final int COLOR_BORDER = 0xFF30363D;

    private static final String TERMUX_PACKAGE = "com.termux";
    private static final String TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService";
    private static final String ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND";
    private static final String EXTRA_RUN_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH";
    private static final String EXTRA_RUN_COMMAND_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS";
    private static final String EXTRA_RUN_COMMAND_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";
    private static final String EXTRA_RUN_COMMAND_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    private static final String EXTRA_RUN_COMMAND_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION";
    private static final String EXTRA_RUN_COMMAND_SHELL_NAME = "com.termux.RUN_COMMAND_SHELL_NAME";
    private static final String EXTRA_RUN_COMMAND_SHELL_CREATE_MODE = "com.termux.RUN_COMMAND_SHELL_CREATE_MODE";

    private static final int ACTION_DIFF_STAGED = 1;
    private static final int ACTION_DIFF_UNSTAGED = 2;
    private static final int ACTION_EDIT = 3;
    private static final int ACTION_STAGE = 4;
    private static final int ACTION_UNSTAGE = 5;
    private static final int ACTION_DISCARD = 6;
    private static final int ACTION_COPY = 7;

    private interface Task<T> {
        T run() throws Exception;
    }

    private interface Done<T> {
        void onDone(T value);
    }

    private interface Fail {
        void onFail(String message);
    }

    private interface GitAction {
        TermuxShell.Result run();
    }

    private interface ReleaseFileSelectionCallback {
        void onFilesSelected(List<String> paths);
    }

    private static final class ActionOutcome {
        final GitService.RepoSnapshot snapshot;
        final String output;

        ActionOutcome(GitService.RepoSnapshot snapshot, String output) {
            this.snapshot = snapshot;
            this.output = output == null ? "" : output;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private LinearLayout rootLayout;
    private LinearLayout repoBar;
    private LinearLayout dashboardPanel;
    private LinearLayout tabsBar;
    private FrameLayout contentHost;
    private LinearLayout loadingStrip;
    private ProgressBar loadingSpinner;
    private TextView loadingLabel;
    private TextView repoTitleView;
    private TextView repoSubtitleView;
    private TextView branchView;
    private TextView syncView;
    private TextView changesSummaryView;
    private TextView openGithubButton;
    private final List<TextView> tabLabels = new ArrayList<>();
    private final List<View> tabUnderlines = new ArrayList<>();

    private int selectedTab = TAB_CHANGES;
    private int githubMode = 0; // 0 = pull requests, 1 = issues
    private String repoRoot;
    private GitService.RepoInfo repoInfo;
    private List<GitService.StatusItem> statusItems = new ArrayList<>();
    private List<GitService.Commit> commits = new ArrayList<>();
    private String userName;
    private String userEmail;

    private GitService.AuthInfo authInfo;
    private boolean authLoading;
    private boolean destroyed;

    private List<GitService.PrItem> prs = new ArrayList<>();
    private List<GitService.IssueItem> issues = new ArrayList<>();
    private boolean prsLoaded;
    private boolean issuesLoaded;
    private boolean githubLoading;
    private int githubLoadMode = -1;
    private String prError;
    private String issueError;
    private int githubLoadGeneration;

    private List<GitService.ReleaseItem> releases = new ArrayList<>();
    private boolean releasesLoaded;
    private boolean releasesLoading;
    private String releasesError;
    private int releasesLoadGeneration;
    private ReleaseFileSelectionCallback pendingReleaseFileSelection;

    private File browseDir;

    private int busyCount;
    private String busyLabel = "";
    private int repoEpoch;

    private AlertDialog cloneDialog;
    private EditText cloneParentInput;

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

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        buildRootUi();
        renderAll();
        loadAuth(false);

        String last = prefs.getString(KEY_LAST_REPO, null);
        if (last != null && new File(last).isDirectory()) {
            selectRepo(last);
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        repoEpoch++;
        githubLoadGeneration++;
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PICK_RELEASE_REPO_FILES
                || requestCode == REQUEST_PICK_RELEASE_DEVICE_FILES) {
            final ReleaseFileSelectionCallback callback = pendingReleaseFileSelection;
            pendingReleaseFileSelection = null;
            if (resultCode != RESULT_OK || data == null || callback == null) return;
            if (requestCode == REQUEST_PICK_RELEASE_REPO_FILES) {
                ArrayList<String> paths = data.getStringArrayListExtra(
                        ReleaseFilePickerActivity.EXTRA_RESULT_FILES);
                if (paths != null && !paths.isEmpty()) callback.onFilesSelected(paths);
            } else {
                final ArrayList<Uri> uris = new ArrayList<>();
                ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        Uri uri = clip.getItemAt(i).getUri();
                        if (uri != null) uris.add(uri);
                    }
                } else if (data.getData() != null) {
                    uris.add(data.getData());
                }
                if (!uris.isEmpty()) {
                    runTask("Preparing selected files",
                            () -> stageDeviceReleaseFiles(uris), callback::onFilesSelected);
                }
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQUEST_PICK_REPO) {
            String path = data.getStringExtra(RepoPickerActivity.EXTRA_RESULT);
            if (path != null) selectRepo(path);
        } else if (requestCode == REQUEST_PICK_CLONE_PARENT) {
            String path = data.getStringExtra(RepoPickerActivity.EXTRA_RESULT);
            if (path != null && cloneParentInput != null) {
                cloneParentInput.setText(path);
                cloneParentInput.setSelection(cloneParentInput.getText().length());
            }
        } else if (requestCode == REQUEST_EDIT_FILE) {
            if (repoRoot != null) refreshCurrent(false);
        }
    }

    // ------------------------------------------------------------ root UI

    private void buildRootUi() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(COLOR_BG);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(COLOR_BAR);
        topBar.setPadding(dp(4), 0, dp(4), 0);

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_gh_back);
        back.setColorFilter(COLOR_TEXT);
        back.setBackground(null);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Back to MultiSplit");
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(this);
        title.setText("GitHub");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.01f);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMarginStart(dp(4));
        topBar.addView(title, titleParams);

        ImageButton refresh = new ImageButton(this);
        refresh.setImageResource(R.drawable.ic_gh_refresh);
        refresh.setColorFilter(COLOR_TEXT);
        refresh.setBackground(null);
        refresh.setPadding(dp(12), dp(12), dp(12), dp(12));
        refresh.setContentDescription("Refresh");
        refresh.setOnClickListener(v -> refreshCurrent(
                selectedTab == TAB_GITHUB || selectedTab == TAB_RELEASES));
        topBar.addView(refresh, new LinearLayout.LayoutParams(dp(46), dp(46)));

        ImageButton more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_gh_more);
        more.setColorFilter(COLOR_TEXT);
        more.setBackground(null);
        more.setPadding(dp(12), dp(12), dp(12), dp(12));
        more.setContentDescription("More options");
        more.setOnClickListener(v -> showMoreMenu());
        topBar.addView(more, new LinearLayout.LayoutParams(dp(46), dp(46)));

        rootLayout.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));
        addDivider(rootLayout, COLOR_BORDER);

        loadingStrip = new LinearLayout(this);
        loadingStrip.setOrientation(LinearLayout.HORIZONTAL);
        loadingStrip.setGravity(Gravity.CENTER_VERTICAL);
        loadingStrip.setBackgroundColor(0xFF0A0E14);
        loadingStrip.setPadding(dp(14), dp(7), dp(14), dp(7));
        loadingStrip.setVisibility(View.GONE);
        loadingSpinner = new ProgressBar(this);
        loadingSpinner.setIndeterminate(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            loadingSpinner.setIndeterminateTintList(ColorStateList.valueOf(COLOR_ACCENT));
        }
        loadingStrip.addView(loadingSpinner, new LinearLayout.LayoutParams(dp(16), dp(16)));
        loadingLabel = new TextView(this);
        loadingLabel.setTextColor(COLOR_MUTED);
        loadingLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        LinearLayout.LayoutParams loadingLabelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        loadingLabelParams.setMarginStart(dp(10));
        loadingStrip.addView(loadingLabel, loadingLabelParams);
        rootLayout.addView(loadingStrip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addDivider(rootLayout, COLOR_BORDER);

        LinearLayout repoBarOuter = new LinearLayout(this);
        repoBarOuter.setOrientation(LinearLayout.VERTICAL);
        repoBarOuter.setPadding(dp(12), dp(8), dp(12), dp(4));
        repoBarOuter.setBackgroundColor(COLOR_BG);

        repoBar = new LinearLayout(this);
        repoBar.setOrientation(LinearLayout.HORIZONTAL);
        repoBar.setGravity(Gravity.CENTER_VERTICAL);
        repoBar.setPadding(dp(12), dp(10), dp(10), dp(10));
        repoBar.setClickable(true);
        repoBar.setFocusable(true);
        repoBar.setBackground(rounded(COLOR_SURFACE, dp(14), COLOR_BORDER, dp(1)));
        repoBar.setOnClickListener(v -> showRepoSwitcher());

        ImageView repoIcon = new ImageView(this);
        repoIcon.setImageResource(R.drawable.ic_gh_repo);
        repoIcon.setColorFilter(COLOR_ACCENT);
        repoBar.addView(repoIcon, new LinearLayout.LayoutParams(dp(22), dp(22)));

        LinearLayout repoText = new LinearLayout(this);
        repoText.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams repoTextParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        repoTextParams.setMarginStart(dp(11));
        repoBar.addView(repoText, repoTextParams);

        repoTitleView = new TextView(this);
        repoTitleView.setTextColor(COLOR_TEXT);
        repoTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15f));
        repoTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        repoTitleView.setSingleLine(true);
        repoTitleView.setEllipsize(TextUtils.TruncateAt.END);
        repoText.addView(repoTitleView);

        repoSubtitleView = new TextView(this);
        repoSubtitleView.setTextColor(COLOR_MUTED);
        repoSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        repoSubtitleView.setSingleLine(true);
        repoSubtitleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = dp(2);
        repoText.addView(repoSubtitleView, subParams);

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_gh_chevron);
        chevron.setColorFilter(COLOR_MUTED);
        repoBar.addView(chevron, new LinearLayout.LayoutParams(dp(22), dp(22)));

        repoBarOuter.addView(repoBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        rootLayout.addView(repoBarOuter, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout dashOuter = new LinearLayout(this);
        dashOuter.setOrientation(LinearLayout.VERTICAL);
        dashOuter.setPadding(dp(12), dp(4), dp(12), dp(8));
        dashOuter.setBackgroundColor(COLOR_BG);
        dashboardPanel = buildDashboardPanel();
        dashOuter.addView(dashboardPanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        rootLayout.addView(dashOuter, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setBackgroundColor(COLOR_BG);
        tabsBar.setPadding(dp(4), 0, dp(4), 0);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int tabIndex = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setPadding(dp(2), dp(4), dp(2), 0);
            TextView label = new TextView(this);
            label.setText(TAB_NAMES[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            tab.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            View underline = new View(this);
            underline.setBackgroundColor(COLOR_ACCENT);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(34), dp(3));
            ulp.topMargin = dp(5);
            tab.addView(underline, ulp);
            tab.setOnClickListener(v -> selectTab(tabIndex));
            tabsBar.addView(tab, new LinearLayout.LayoutParams(
                    0, dp(44), 1f));
            tabLabels.add(label);
            tabUnderlines.add(underline);
        }
        rootLayout.addView(tabsBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        addDivider(rootLayout, COLOR_BORDER);

        contentHost = new FrameLayout(this);
        contentHost.setBackgroundColor(COLOR_BG);
        rootLayout.addView(contentHost, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(rootLayout);
    }

    private LinearLayout buildDashboardPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(13), dp(11), dp(13), dp(11));
        panel.setBackground(rounded(COLOR_SURFACE, dp(14), COLOR_BORDER, dp(1)));

        LinearLayout branchRow = new LinearLayout(this);
        branchRow.setOrientation(LinearLayout.HORIZONTAL);
        branchRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView branchIcon = new ImageView(this);
        branchIcon.setImageResource(R.drawable.ic_gh_branch);
        branchIcon.setColorFilter(COLOR_ACCENT);
        branchRow.addView(branchIcon, new LinearLayout.LayoutParams(dp(17), dp(17)));

        branchView = new TextView(this);
        branchView.setTextColor(COLOR_TEXT);
        branchView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        branchView.setTypeface(Typeface.DEFAULT_BOLD);
        branchView.setSingleLine(true);
        branchView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams branchParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        branchParams.setMarginStart(dp(7));
        branchRow.addView(branchView, branchParams);

        syncView = new TextView(this);
        syncView.setTextColor(COLOR_MUTED);
        syncView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        syncView.setSingleLine(true);
        syncView.setGravity(Gravity.END);
        branchRow.addView(syncView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        panel.addView(branchRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        changesSummaryView = new TextView(this);
        changesSummaryView.setTextColor(COLOR_MUTED);
        changesSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        changesSummaryView.setLineSpacing(0f, 1.12f);
        changesSummaryView.setMaxLines(3);
        changesSummaryView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        summaryParams.topMargin = dp(7);
        panel.addView(changesSummaryView, summaryParams);

        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);
        actions.addView(makePillButton("FETCH", false, v -> doFetch()));
        addPillSpacing(actions);
        actions.addView(makePillButton("PULL", false, v -> doPull()));
        addPillSpacing(actions);
        actions.addView(makePillButton("PUSH", true, v -> doPush()));
        addPillSpacing(actions);
        actions.addView(makePillButton("BRANCHES", false, v -> showBranchesDialog()));
        addPillSpacing(actions);
        actions.addView(makePillButton("TERMUX", false, v -> openInTermux()));
        addPillSpacing(actions);
        openGithubButton = makePillButton("OPEN GITHUB", false, v -> {
            if (repoInfo != null && repoInfo.webUrl != null) openUrl(repoInfo.webUrl);
        });
        actions.addView(openGithubButton);
        actionScroll.addView(actions);
        panel.addView(actionScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return panel;
    }

    private void addPillSpacing(LinearLayout row) {
        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(dp(8), dp(1)));
    }

    private TextView makePillButton(String text, boolean accent, View.OnClickListener listener) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setLetterSpacing(0.04f);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        if (accent) {
            button.setTextColor(0xFF0D1117);
            button.setBackground(rounded(COLOR_ACCENT, dp(9), 0, 0));
        } else {
            button.setTextColor(COLOR_TEXT);
            button.setBackground(rounded(COLOR_SURFACE_2, dp(9), COLOR_BORDER, dp(1)));
        }
        button.setOnClickListener(listener);
        return button;
    }

    private GradientDrawable rounded(int fill, int radius, int strokeColor, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, strokeColor);
        return drawable;
    }

    private void addDivider(LinearLayout parent, int color) {
        View divider = new View(this);
        divider.setBackgroundColor(color);
        parent.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
    }

    private void updateBusyUi() {
        if (loadingStrip == null) return;
        if (busyCount > 0) {
            loadingStrip.setVisibility(View.VISIBLE);
            loadingLabel.setText((busyLabel == null || busyLabel.isEmpty() ? "Working" : busyLabel) + "…");
        } else {
            loadingStrip.setVisibility(View.GONE);
        }
    }

    private boolean guardBusy() {
        if (busyCount > 0) {
            Toast.makeText(this, "Please wait for the current operation to finish.", Toast.LENGTH_SHORT).show();
            return true;
        }
        return false;
    }

    private <T> void runTask(String label, Task<T> task, Done<T> done) {
        runTask(label, task, done, null);
    }

    private <T> void runTask(String label, Task<T> task, Done<T> done, Fail fail) {
        busyCount++;
        busyLabel = label;
        updateBusyUi();
        executor.execute(() -> {
            T value = null;
            String error = null;
            try {
                value = task.run();
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final T finalValue = value;
            final String finalError = error;
            mainHandler.post(() -> {
                if (destroyed) return;
                busyCount = Math.max(0, busyCount - 1);
                updateBusyUi();
                if (finalError != null) {
                    if (fail != null) fail.onFail(finalError);
                    else showError(label + " failed", finalError);
                } else {
                    done.onDone(finalValue);
                }
            });
        });
    }

    // ------------------------------------------------------------ rendering

    private void renderAll() {
        renderRepoBar();
        renderDashboard();
        renderTabs();
        renderContent();
    }

    private void renderRepoBar() {
        if (repoRoot == null) {
            repoTitleView.setText("Choose a repository");
            repoSubtitleView.setText("Tap to open, clone with gh, or enter a path");
        } else {
            repoTitleView.setText(repoInfo == null ? repoRoot : repoInfo.displayName());
            repoSubtitleView.setText(repoRoot);
        }
    }

    private void renderDashboard() {
        View parent = (View) dashboardPanel.getParent();
        if (repoRoot == null || repoInfo == null) {
            if (parent != null) parent.setVisibility(View.GONE);
            dashboardPanel.setVisibility(View.GONE);
            tabsBar.setVisibility(View.GONE);
            return;
        }
        if (parent != null) parent.setVisibility(View.VISIBLE);
        dashboardPanel.setVisibility(View.VISIBLE);
        tabsBar.setVisibility(View.VISIBLE);

        GitService.RepoInfo info = repoInfo;
        branchView.setText(info.detached ? "detached HEAD" : info.branch);
        if (info.hasUpstream) {
            syncView.setText("→ " + info.upstream + "  ↑" + info.ahead + " ↓" + info.behind);
        } else {
            syncView.setText("no upstream");
        }

        if (openGithubButton != null) {
            openGithubButton.setVisibility(info.webUrl == null ? View.GONE : View.VISIBLE);
            if (openGithubButton.getVisibility() == View.GONE) {
                View previous = (View) openGithubButton.getParent();
                // The spacer before the button lives in the same LinearLayout.
                if (previous instanceof LinearLayout) {
                    LinearLayout row = (LinearLayout) previous;
                    int index = row.indexOfChild(openGithubButton);
                    if (index > 0) row.getChildAt(index - 1).setVisibility(View.GONE);
                }
            } else {
                LinearLayout row = (LinearLayout) openGithubButton.getParent();
                int index = row.indexOfChild(openGithubButton);
                if (index > 0) row.getChildAt(index - 1).setVisibility(View.VISIBLE);
            }
        }

        StringBuilder summary = new StringBuilder();
        if (info.dirtyCount == 0) {
            summary.append("Working tree clean");
            if (!info.hasHead) summary.append(" • no commits yet");
        } else {
            summary.append(info.dirtyCount).append(info.dirtyCount == 1 ? " changed" : " changed");
            summary.append(" • ").append(info.stagedCount).append(" staged");
            summary.append(" • ").append(info.unstagedCount).append(" unstaged");
        }
        if (info.hasHead && info.lastHash != null && !info.lastHash.isEmpty()) {
            summary.append("\nLatest: ").append(info.lastHash).append(' ')
                    .append(info.lastSubject == null ? "" : info.lastSubject);
            if (info.lastAuthor != null && !info.lastAuthor.isEmpty()) {
                summary.append(" — ").append(info.lastAuthor);
                if (info.lastDate != null && !info.lastDate.isEmpty()) {
                    summary.append(", ").append(info.lastDate);
                }
            }
        } else {
            summary.append("\nNo commits yet");
        }
        changesSummaryView.setText(summary);

        // The Open GitHub pill is created conditionally in buildDashboardPanel; rebuild the
        // dashboard only if the remote availability changed is handled on next full UI refresh.
        // Here we simply keep the existing action row and update its text fields.
    }

    private void renderTabs() {
        if (tabsBar == null) return;
        tabsBar.setVisibility(repoRoot == null ? View.GONE : View.VISIBLE);
        if (repoRoot == null) return;
        for (int i = 0; i < tabLabels.size(); i++) {
            boolean active = i == selectedTab;
            String label = TAB_NAMES[i];
            if (i == TAB_CHANGES && repoInfo != null && repoInfo.dirtyCount > 0) {
                label = "Changes " + repoInfo.dirtyCount;
            }
            tabLabels.get(i).setText(label);
            tabLabels.get(i).setTextColor(active ? COLOR_ACCENT : COLOR_MUTED);
            tabUnderlines.get(i).setVisibility(active ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void selectTab(int tab) {
        if (selectedTab == tab) return;
        selectedTab = tab;
        renderTabs();
        renderContent();
        if (tab == TAB_GITHUB) loadGithubCurrent(false);
        else if (tab == TAB_RELEASES) loadReleases(false);
    }

    private void renderContent() {
        if (contentHost == null) return;
        contentHost.removeAllViews();
        if (repoRoot == null || repoInfo == null) {
            contentHost.addView(buildOnboardingView());
            return;
        }
        switch (selectedTab) {
            case TAB_HISTORY:
                contentHost.addView(buildHistoryView());
                break;
            case TAB_GITHUB:
                contentHost.addView(buildGithubView());
                break;
            case TAB_RELEASES:
                contentHost.addView(buildReleasesView());
                break;
            case TAB_FILES:
                contentHost.addView(buildFilesView());
                break;
            case TAB_CHANGES:
            default:
                contentHost.addView(buildChangesView());
                break;
        }
    }

    private ScrollView makePageScroll() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.setFillViewport(true);
        return scroll;
    }

    private LinearLayout makePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(12), dp(14), dp(26));
        page.setBackgroundColor(COLOR_BG);
        return page;
    }

    // ------------------------------------------------------------ auth / onboarding

    private void loadAuth(boolean force) {
        if (authLoading) return;
        if (!force && authInfo != null) return;
        authLoading = true;
        if (repoRoot == null) renderContent();
        executor.execute(() -> {
            GitService.AuthInfo info = GitService.authInfo();
            mainHandler.post(() -> {
                if (destroyed) return;
                authLoading = false;
                authInfo = info;
                if (repoRoot == null) renderContent();
            });
        });
    }

    private View buildOnboardingView() {
        ScrollView scroll = makePageScroll();
        LinearLayout page = makePage();

        TextView heading = new TextView(this);
        heading.setText("GitHub workspace");
        heading.setTextColor(COLOR_TEXT);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(23f));
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(heading);

        TextView intro = new TextView(this);
        intro.setText("Pick a local Git repository or clone one with GitHub CLI. "
                + "Then edit files, inspect diffs, stage changes, commit, push, and work with pull requests and issues.");
        intro.setTextColor(COLOR_MUTED);
        intro.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        intro.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams introParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        introParams.topMargin = dp(7);
        page.addView(intro, introParams);

        LinearLayout authCard = new LinearLayout(this);
        authCard.setOrientation(LinearLayout.VERTICAL);
        authCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        authCard.setBackground(rounded(COLOR_SURFACE, dp(14), COLOR_BORDER, dp(1)));
        LinearLayout.LayoutParams authParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authParams.topMargin = dp(16);
        page.addView(authCard, authParams);

        TextView authTitle = new TextView(this);
        authTitle.setText("GITHUB CLI");
        authTitle.setTextColor(COLOR_MUTED);
        authTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
        authTitle.setTypeface(Typeface.DEFAULT_BOLD);
        authTitle.setLetterSpacing(0.08f);
        authCard.addView(authTitle);

        TextView authStatus = new TextView(this);
        authStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        authStatus.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams authStatusParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authStatusParams.topMargin = dp(5);
        authCard.addView(authStatus, authStatusParams);

        TextView authDetail = new TextView(this);
        authDetail.setTextColor(COLOR_MUTED);
        authDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        authDetail.setLineSpacing(0f, 1.12f);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        detailParams.topMargin = dp(3);
        authCard.addView(authDetail, detailParams);

        if (authInfo == null) {
            authStatus.setText(authLoading ? "Checking gh auth status…" : "Not checked yet");
            authStatus.setTextColor(COLOR_MUTED);
            authDetail.setText("gh is optional for local Git work; it is required for GitHub API features.");
        } else if (authInfo.loggedIn) {
            authStatus.setText(authInfo.account == null ? "Signed in" : "Signed in as @" + authInfo.account);
            authStatus.setTextColor(COLOR_GREEN);
            authDetail.setText("gh auth is ready for clone, pull requests, and issues.");
        } else {
            authStatus.setText("Not signed in to GitHub CLI");
            authStatus.setTextColor(COLOR_WARNING);
            authDetail.setText("Tap Sign in to open Termux and run gh auth login. Local Git commits still work without it.");
        }

        LinearLayout authActions = new LinearLayout(this);
        authActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams authActionsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authActionsParams.topMargin = dp(10);
        authCard.addView(authActions, authActionsParams);

        boolean signedIn = authInfo != null && authInfo.loggedIn;
        authActions.addView(makePillButton(authInfo == null && authLoading ? "CHECKING…" : "CHECK AGAIN",
                false, v -> {
                    if (guardBusy()) return;
                    loadAuth(true);
                }));
        addPillSpacing(authActions);
        authActions.addView(makePillButton(signedIn ? "OPEN TERMUX" : "SIGN IN WITH GH",
                !signedIn, v -> {
                    if (signedIn) openInTermux();
                    else openTermuxAuth();
                }));

        TextView actionsLabel = new TextView(this);
        actionsLabel.setText("START");
        actionsLabel.setTextColor(COLOR_MUTED);
        actionsLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
        actionsLabel.setTypeface(Typeface.DEFAULT_BOLD);
        actionsLabel.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams alParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alParams.topMargin = dp(20);
        alParams.bottomMargin = dp(8);
        page.addView(actionsLabel, alParams);

        page.addView(makeOnboardAction(R.drawable.ic_gh_repo, "Choose repository folder",
                "Browse folders under Termux home and storage", v -> {
                    if (guardBusy()) return;
                    launchFolderPicker(REQUEST_PICK_REPO, TermuxShell.TERMUX_HOME);
                }));
        page.addView(makeOnboardAction(R.drawable.ic_gh_branch, "Clone with GitHub CLI",
                "gh repo clone owner/repo into a folder", v -> {
                    if (guardBusy()) return;
                    showCloneDialog();
                }));
        page.addView(makeOnboardAction(R.drawable.ic_gh_edit, "Enter repository path",
                "Type or paste the path to a local clone", v -> {
                    if (guardBusy()) return;
                    showEnterPathDialog();
                }));

        List<String> recent = readRecentExisting();
        if (!recent.isEmpty()) {
            TextView recentLabel = new TextView(this);
            recentLabel.setText("RECENT REPOSITORIES");
            recentLabel.setTextColor(COLOR_MUTED);
            recentLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
            recentLabel.setTypeface(Typeface.DEFAULT_BOLD);
            recentLabel.setLetterSpacing(0.08f);
            LinearLayout.LayoutParams rlParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlParams.topMargin = dp(20);
            rlParams.bottomMargin = dp(8);
            page.addView(recentLabel, rlParams);
            for (String path : recent) {
                page.addView(makeRecentRow(path));
            }
        }

        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View makeOnboardAction(int iconRes, String title, String subtitle, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(12), dp(12), dp(12));
        row.setBackground(rounded(COLOR_SURFACE, dp(13), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(COLOR_ACCENT);
        row.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textParams.setMarginStart(dp(12));
        row.addView(texts, textParams);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(COLOR_TEXT);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(titleView);

        TextView subView = new TextView(this);
        subView.setText(subtitle);
        subView.setTextColor(COLOR_MUTED);
        subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(2);
        texts.addView(subView, sp);

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_gh_chevron);
        chevron.setColorFilter(COLOR_MUTED);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(9);
        row.setLayoutParams(lp);
        row.setOnClickListener(listener);
        return row;
    }

    private View makeRecentRow(String path) {
        File file = new File(path);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(11), dp(12), dp(11));
        row.setBackground(rounded(COLOR_SURFACE, dp(12), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_gh_repo);
        icon.setColorFilter(COLOR_MUTED);
        row.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(dp(11));
        row.addView(texts, tp);

        TextView name = new TextView(this);
        name.setText(file.getName().isEmpty() ? path : file.getName());
        name.setTextColor(COLOR_TEXT);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);

        TextView full = new TextView(this);
        full.setText(path);
        full.setTextColor(COLOR_MUTED);
        full.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        full.setSingleLine(true);
        full.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(full);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> {
            if (guardBusy()) return;
            selectRepo(path);
        });
        return row;
    }

    // ------------------------------------------------------------ repo selection / clone / prefs

    private void selectRepo(String path) {
        if (guardBusy()) return;
        final String expanded = GitService.expandUserPath(path);
        final int epoch = ++repoEpoch;
        runTask("Opening repository", () -> GitService.loadSnapshot(expanded), snapshot -> {
            if (epoch != repoEpoch) return;
            applySnapshot(snapshot, true);
        }, message -> {
            if (epoch == repoEpoch) showError("Could not open repository", message);
        });
    }

    private void applySnapshot(GitService.RepoSnapshot snapshot, boolean switchingRepo) {
        boolean rootChanged = repoRoot == null || !repoRoot.equals(snapshot.info.root);
        repoRoot = snapshot.info.root;
        repoInfo = snapshot.info;
        statusItems = snapshot.status == null ? new ArrayList<>() : snapshot.status;
        commits = snapshot.commits == null ? new ArrayList<>() : snapshot.commits;
        userName = snapshot.userName;
        userEmail = snapshot.userEmail;

        boolean reset = switchingRepo || rootChanged;
        if (switchingRepo) {
            selectedTab = TAB_CHANGES;
        }
        if (reset) {
            browseDir = new File(repoRoot);
            resetGithubState();
        } else if (browseDir == null || !isInsideRepo(browseDir)) {
            browseDir = new File(repoRoot);
        }
        if (switchingRepo) rememberRepo(repoRoot);
        renderAll();
    }

    private void resetGithubState() {
        githubLoadGeneration++;
        prs = new ArrayList<>();
        issues = new ArrayList<>();
        prsLoaded = false;
        issuesLoaded = false;
        githubLoading = false;
        githubLoadMode = -1;
        prError = null;
        issueError = null;
        releasesLoadGeneration++;
        releases = new ArrayList<>();
        releasesLoaded = false;
        releasesLoading = false;
        releasesError = null;
    }

    private void cancelGithubLoad() {
        githubLoadGeneration++;
        githubLoading = false;
        githubLoadMode = -1;
    }

    private void cancelReleasesLoad() {
        releasesLoadGeneration++;
        releasesLoading = false;
    }

    private boolean isInsideRepo(File dir) {
        if (repoRoot == null || dir == null) return false;
        try {
            String rootPath = new File(repoRoot).getCanonicalPath();
            String dirPath = dir.getCanonicalPath();
            return dirPath.equals(rootPath) || dirPath.startsWith(rootPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    private List<String> readRawRecent() {
        List<String> result = new ArrayList<>();
        String raw = prefs.getString(KEY_RECENT, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                String path = array.optString(i, "");
                if (!path.isEmpty()) result.add(path);
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private List<String> readRecentExisting() {
        List<String> result = new ArrayList<>();
        for (String path : readRawRecent()) {
            if (new File(path).isDirectory()) result.add(path);
        }
        return result;
    }

    private void rememberRepo(String path) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        values.add(path);
        for (String existing : readRawRecent()) {
            if (values.size() >= 8) break;
            if (new File(existing).isDirectory()) values.add(existing);
        }
        JSONArray array = new JSONArray();
        for (String value : values) array.put(value);
        prefs.edit()
                .putString(KEY_LAST_REPO, path)
                .putString(KEY_RECENT, array.toString())
                .apply();
    }

    private void forgetRepo() {
        prefs.edit().remove(KEY_LAST_REPO).remove(KEY_RECENT).apply();
        repoEpoch++;
        cancelGithubLoad();
        repoRoot = null;
        repoInfo = null;
        statusItems = new ArrayList<>();
        commits = new ArrayList<>();
        browseDir = null;
        selectedTab = TAB_CHANGES;
        renderAll();
        loadAuth(false);
    }

    private void launchFolderPicker(int requestCode, String startPath) {
        Intent intent = new Intent(this, RepoPickerActivity.class);
        intent.putExtra(RepoPickerActivity.EXTRA_START, startPath);
        startActivityForResult(intent, requestCode);
    }

    private void showEnterPathDialog() {
        final EditText input = makeInput(TermuxShell.TERMUX_HOME, "/path/to/repository", true);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Open repository path")
                .setView(wrapDialogView(input))
                .setPositiveButton("Open", (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (!value.isEmpty()) selectRepo(value);
                })
                .setNeutralButton("Browse…", (d, w) -> {
                    launchFolderPicker(REQUEST_PICK_REPO, TermuxShell.TERMUX_HOME);
                })
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        focusDialogInput(dialog, input);
    }

    private void showCloneDialog() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(makeDialogLabel("REPOSITORY"));
        final EditText repoInput = makeInput("", "owner/repo or GitHub URL", true);
        body.addView(repoInput);

        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(12);
        body.addView(makeDialogLabel("PARENT FOLDER"), gap);
        LinearLayout parentRow = new LinearLayout(this);
        parentRow.setOrientation(LinearLayout.HORIZONTAL);
        parentRow.setGravity(Gravity.CENTER_VERTICAL);
        cloneParentInput = makeInput(TermuxShell.TERMUX_HOME, "/path/to/parent", true);
        parentRow.addView(cloneParentInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView browse = makePillButton("BROWSE", false, v -> {
            String start = cloneParentInput.getText().toString().trim();
            File startFile = new File(GitService.expandUserPath(start));
            launchFolderPicker(REQUEST_PICK_CLONE_PARENT,
                    startFile.isDirectory() ? startFile.getAbsolutePath() : TermuxShell.TERMUX_HOME);
        });
        LinearLayout.LayoutParams browseParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        browseParams.setMarginStart(dp(8));
        parentRow.addView(browse, browseParams);
        body.addView(parentRow);

        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap2.topMargin = dp(12);
        body.addView(makeDialogLabel("FOLDER NAME (OPTIONAL)"), gap2);
        final EditText nameInput = makeInput("", "defaults to the repository name", true);
        body.addView(nameInput);

        TextView hint = new TextView(this);
        hint.setText("Runs gh repo clone in the parent folder. Authentication is handled by gh.");
        hint.setTextColor(COLOR_MUTED);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        hint.setLineSpacing(0f, 1.12f);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(12);
        body.addView(hint, hintParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Clone with gh")
                .setView(wrapDialogView(body))
                .setPositiveButton("Clone", null)
                .setNegativeButton("Cancel", null)
                .create();
        cloneDialog = dialog;
        dialog.setOnDismissListener(d -> {
            cloneDialog = null;
            cloneParentInput = null;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String repo = repoInput.getText().toString().trim();
            String parent = cloneParentInput == null ? "" : cloneParentInput.getText().toString().trim();
            String folder = nameInput.getText().toString().trim();
            if (repo.isEmpty()) {
                Toast.makeText(this, "Enter a repository", Toast.LENGTH_SHORT).show();
                return;
            }
            if (repo.startsWith("-") || repo.contains("\n") || repo.contains("\r") || repo.contains(" ")) {
                Toast.makeText(this, "Invalid repository name", Toast.LENGTH_SHORT).show();
                return;
            }
            File parentDir = new File(GitService.expandUserPath(parent));
            if (!parentDir.isDirectory()) {
                Toast.makeText(this, "Parent folder does not exist", Toast.LENGTH_SHORT).show();
                return;
            }
            if (folder.isEmpty()) folder = deriveRepoFolderName(repo);
            if (folder.isEmpty() || folder.equals(".") || folder.equals("..")
                    || folder.startsWith("-") || folder.contains("/")
                    || folder.contains("\\") || folder.contains("\n")) {
                Toast.makeText(this, "Enter a valid folder name", Toast.LENGTH_SHORT).show();
                return;
            }
            final File target = new File(parentDir, folder);
            if (target.exists()) {
                Toast.makeText(this, "Destination already exists: " + target.getName(),
                        Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            doClone(repo, parentDir, target);
        });
        focusDialogInput(dialog, repoInput);
    }

    private static String deriveRepoFolderName(String spec) {
        String value = spec.trim();
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (value.endsWith(".git")) value = value.substring(0, value.length() - 4);
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf(':'));
        if (slash >= 0) value = value.substring(slash + 1);
        return value;
    }

    private void doClone(String repo, File parentDir, File target) {
        if (guardBusy()) return;
        final int epoch = repoEpoch;
        final String rootBefore = repoRoot;
        runTask("Cloning " + repo, () -> {
            TermuxShell.Result result = TermuxShell.run(parentDir, GitService.TIMEOUT_NETWORK,
                    TermuxShell.GH, "repo", "clone", repo, target.getName());
            if (!result.ok()) throw new IOException(result.failureText());
            return GitService.loadSnapshot(target.getAbsolutePath());
        }, snapshot -> {
            if (epoch != repoEpoch) return;
            // A successful clone switches to the new repository.
            repoEpoch++;
            applySnapshot(snapshot, true);
            Toast.makeText(this, "Cloned " + repo, Toast.LENGTH_SHORT).show();
        }, message -> {
            if (epoch == repoEpoch && (repoRoot == null ? rootBefore == null : repoRoot.equals(rootBefore))) {
                showError("Clone failed", message);
            }
        });
    }

    // ------------------------------------------------------------ menus / sync

    private void showRepoSwitcher() {
        if (guardBusy()) return;
        final List<String> labels = new ArrayList<>();
        final List<String> actions = new ArrayList<>();
        labels.add("Choose folder…");
        actions.add("pick");
        labels.add("Clone with gh…");
        actions.add("clone");
        labels.add("Enter path…");
        actions.add("path");
        List<String> recents = readRawRecent();
        for (String path : recents) {
            if (!new File(path).isDirectory()) continue;
            if (repoRoot != null && repoRoot.equals(path)) continue;
            labels.add("Recent: " + path);
            actions.add("repo:" + path);
        }
        new AlertDialog.Builder(this)
                .setTitle("Switch repository")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String action = actions.get(which);
                    if (action.equals("pick")) {
                        launchFolderPicker(REQUEST_PICK_REPO, repoRoot == null ? TermuxShell.TERMUX_HOME : repoRoot);
                    } else if (action.equals("clone")) {
                        showCloneDialog();
                    } else if (action.equals("path")) {
                        showEnterPathDialog();
                    } else if (action.startsWith("repo:")) {
                        selectRepo(action.substring("repo:".length()));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showMoreMenu() {
        List<String> labels = new ArrayList<>();
        final List<String> actions = new ArrayList<>();
        if (repoRoot != null) {
            labels.add("Branches");
            actions.add("branches");
            labels.add("Open in Termux");
            actions.add("termux");
            if (repoInfo != null && repoInfo.webUrl != null) {
                labels.add("Open on GitHub");
                actions.add("web");
            }
            labels.add("Refresh repository");
            actions.add("refresh");
        }
        labels.add("GitHub CLI status");
        actions.add("auth");
        if (repoRoot != null) {
            labels.add("Forget repository and recent list");
            actions.add("forget");
        }
        new AlertDialog.Builder(this)
                .setTitle("GitHub options")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String action = actions.get(which);
                    switch (action) {
                        case "branches":
                            showBranchesDialog();
                            break;
                        case "termux":
                            openInTermux();
                            break;
                        case "web":
                            if (repoInfo != null && repoInfo.webUrl != null) openUrl(repoInfo.webUrl);
                            break;
                        case "refresh":
                            refreshCurrent(selectedTab == TAB_GITHUB || selectedTab == TAB_RELEASES);
                            break;
                        case "auth":
                            showAuthStatusDialog();
                            break;
                        case "forget":
                            confirmForgetRepo();
                            break;
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showAuthStatusDialog() {
        if (guardBusy()) return;
        runTask("Checking GitHub CLI", () -> GitService.authInfo(), info -> {
            authInfo = info;
            String title = info.loggedIn
                    ? (info.account == null ? "Signed in to GitHub CLI" : "Signed in as @" + info.account)
                    : "GitHub CLI is not signed in";
            String body = info.output == null || info.output.trim().isEmpty()
                    ? "Run gh auth login in Termux." : info.output.trim();
            if (!info.loggedIn) {
                new AlertDialog.Builder(this)
                        .setTitle(title)
                        .setMessage(body + "\n\nRun `gh auth login` in Termux to sign in.")
                        .setPositiveButton("Sign in with gh", (d, w) -> openTermuxAuth())
                        .setNegativeButton("Close", null)
                        .show();
            } else {
                showTextDialog(title, body, true);
            }
            if (repoRoot == null) renderContent();
        });
    }

    private void confirmForgetRepo() {
        new AlertDialog.Builder(this)
                .setTitle("Forget repository?")
                .setMessage("This only removes the saved recent list and closes the current repo view. "
                        + "No files or Git data are changed.")
                .setPositiveButton("Forget", (d, w) -> forgetRepo())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void refreshCurrent(boolean resetGithubLists) {
        if (guardBusy()) return;
        if (repoRoot == null) {
            loadAuth(true);
            renderContent();
            return;
        }
        final String root = repoRoot;
        final int epoch = repoEpoch;
        if (resetGithubLists) {
            cancelGithubLoad();
            prsLoaded = false;
            issuesLoaded = false;
            prError = null;
            issueError = null;
            cancelReleasesLoad();
            releasesLoaded = false;
            releasesError = null;
        }
        runTask("Refreshing repository", () -> GitService.loadSnapshot(root), snapshot -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            applySnapshot(snapshot, false);
            if (selectedTab == TAB_GITHUB) {
                loadGithubCurrent(true);
            } else if (selectedTab == TAB_RELEASES) {
                loadReleases(true);
            }
        }, message -> {
            if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                showError("Refresh failed", message);
            }
        });
    }

    private void runAction(String taskLabel, GitAction action, String successToast,
                           boolean showOutput, Runnable after) {
        if (guardBusy()) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        if (root == null) return;
        runTask(taskLabel, () -> {
            TermuxShell.Result result = action.run();
            if (!result.ok()) throw new IOException(result.failureText());
            GitService.RepoSnapshot snapshot = GitService.loadSnapshot(root);
            return new ActionOutcome(snapshot, result.outputTrimmed());
        }, outcome -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            applySnapshot(outcome.snapshot, false);
            if (showOutput) {
                showTextDialog(taskLabel + " complete",
                        outcome.output.isEmpty() ? "Done." : outcome.output, true);
            } else if (successToast != null && !successToast.isEmpty()) {
                Toast.makeText(this, successToast, Toast.LENGTH_SHORT).show();
            }
            if (after != null) after.run();
        }, message -> {
            if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                showError(taskLabel + " failed", message);
            }
        });
    }

    private void doFetch() {
        if (guardBusy() || repoRoot == null) return;
        runAction("Fetch", () -> GitService.fetch(repoRoot), null, true, null);
    }

    private void doPull() {
        if (guardBusy() || repoRoot == null) return;
        runAction("Pull", () -> GitService.pull(repoRoot), null, true, null);
    }

    private void doPush() {
        if (guardBusy() || repoRoot == null) return;
        if (repoInfo == null) return;
        if (repoInfo.detached || "HEAD".equals(repoInfo.branch)) {
            showInfo("Detached HEAD", "Check out a branch before pushing.");
            return;
        }
        final boolean hasUpstream = repoInfo.hasUpstream;
        final String branch = repoInfo.branch;
        runAction("Push", () -> GitService.push(repoRoot, hasUpstream, branch), null, true, null);
    }

    private void showBranchesDialog() {
        if (guardBusy() || repoRoot == null) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        runTask("Loading branches", () -> GitService.branches(root), branches -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            if (branches.isEmpty()) {
                showInfo("Branches", "No branches found.");
                return;
            }
            String[] labels = new String[branches.size()];
            for (int i = 0; i < branches.size(); i++) {
                GitService.Branch b = branches.get(i);
                String label = (b.current ? "● " : "   ") + b.name;
                if (b.remote) label += "  (remote)";
                else if (b.upstream != null && !b.upstream.isEmpty()) label += "  → " + b.upstream;
                labels[i] = label;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Branches")
                    .setItems(labels, (d, which) -> {
                        GitService.Branch selected = branches.get(which);
                        if (selected.current) {
                            Toast.makeText(this, "Already on " + selected.name, Toast.LENGTH_SHORT).show();
                        } else {
                            selectBranch(selected);
                        }
                    })
                    .setNeutralButton("New branch", (d, w) -> showNewBranchDialog())
                    .setNegativeButton("Close", null)
                    .show();
        });
    }

    private void selectBranch(GitService.Branch branch) {
        if (guardBusy() || repoRoot == null) return;
        final GitService.Branch selected = branch;
        runAction("Checkout " + selected.name,
                () -> GitService.checkoutBranch(repoRoot, selected),
                "Switched to " + selected.name, false, () -> {
                    cancelGithubLoad();
                    prsLoaded = false;
                    issuesLoaded = false;
                    if (repoRoot != null) browseDir = new File(repoRoot);
                    renderAll();
                });
    }

    private void showNewBranchDialog() {
        if (guardBusy() || repoRoot == null) return;
        final EditText input = makeInput("", "feature/my-change", true);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Create branch")
                .setView(wrapDialogView(input))
                .setPositiveButton("Create", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(this, "Enter a branch name", Toast.LENGTH_SHORT).show();
                return;
            }
            if (guardBusy()) return;
            dialog.dismiss();
            runAction("Create branch", () -> GitService.createBranch(repoRoot, name),
                    "Created " + name, false, () -> {
                        cancelGithubLoad();
                        prsLoaded = false;
                        issuesLoaded = false;
                        if (repoRoot != null) browseDir = new File(repoRoot);
                        renderAll();
                    });
        });
        focusDialogInput(dialog, input);
    }

    // ------------------------------------------------------------ changes tab

    private View buildChangesView() {
        ScrollView scroll = makePageScroll();
        LinearLayout page = makePage();

        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView commitButton = makePillButton("COMMIT", true, v -> openCommitDialog());
        actions.addView(commitButton);
        addPillSpacing(actions);
        TextView stageAll = makePillButton("STAGE ALL", false, v -> doStageAll());
        stageAll.setAlpha(repoInfo != null && repoInfo.unstagedCount > 0 ? 1f : 0.42f);
        actions.addView(stageAll);
        addPillSpacing(actions);
        TextView unstageAll = makePillButton("UNSTAGE ALL", false, v -> doUnstageAll());
        unstageAll.setAlpha(repoInfo != null && repoInfo.stagedCount > 0 ? 1f : 0.42f);
        actions.addView(unstageAll);
        actionScroll.addView(actions);
        page.addView(actionScroll);

        TextView counts = new TextView(this);
        counts.setTextColor(COLOR_MUTED);
        counts.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        counts.setPadding(0, dp(10), 0, dp(4));
        if (repoInfo != null) {
            counts.setText(repoInfo.dirtyCount + (repoInfo.dirtyCount == 1 ? " changed file" : " changed files")
                    + "  •  " + repoInfo.stagedCount + " staged  •  " + repoInfo.unstagedCount + " unstaged");
        }
        page.addView(counts);

        if (statusItems.isEmpty()) {
            page.addView(makeEmptyCard(R.drawable.ic_gh_check, COLOR_GREEN,
                    "Working tree clean",
                    repoInfo != null && !repoInfo.hasHead
                            ? "Create a file in the Files tab, then stage and commit it."
                            : "No local changes to commit. Pull to sync with your remote, or review History."));
            scroll.addView(page, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scroll;
        }

        boolean anyConflict = false;
        for (GitService.StatusItem item : statusItems) {
            if (item.conflict()) {
                anyConflict = true;
                break;
            }
        }
        if (anyConflict) {
            TextView warning = new TextView(this);
            warning.setText("Merge conflicts detected. Resolve each file, then stage it to mark it resolved.");
            warning.setTextColor(COLOR_WARNING);
            warning.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
            warning.setLineSpacing(0f, 1.12f);
            warning.setPadding(dp(12), dp(10), dp(12), dp(10));
            warning.setBackground(rounded(0xFF2B2110, dp(11), COLOR_WARNING, dp(1)));
            LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wp.topMargin = dp(8);
            page.addView(warning, wp);
        }

        int shown = Math.min(statusItems.size(), 500);
        for (int i = 0; i < shown; i++) {
            page.addView(makeStatusRow(statusItems.get(i)));
        }
        if (statusItems.size() > shown) {
            TextView note = new TextView(this);
            note.setText("Showing first " + shown + " of " + statusItems.size() + " changed files.");
            note.setTextColor(COLOR_MUTED);
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
            note.setPadding(0, dp(8), 0, 0);
            page.addView(note);
        }
        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View makeStatusRow(GitService.StatusItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(11), dp(10), dp(8), dp(10));
        row.setBackground(rounded(COLOR_SURFACE, dp(12), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        TextView badge = new TextView(this);
        badge.setText(String.valueOf(item.code()));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        int fg;
        int bg;
        if (item.conflict()) {
            fg = COLOR_RED;
            bg = 0xFF34171A;
        } else if (item.untracked()) {
            fg = COLOR_WARNING;
            bg = 0xFF2D2310;
        } else if (item.staged() && item.hasUnstaged()) {
            fg = COLOR_PURPLE;
            bg = 0xFF2A1D3D;
        } else if (item.staged()) {
            fg = COLOR_GREEN;
            bg = 0xFF102A1B;
        } else {
            fg = COLOR_WARNING;
            bg = 0xFF2D2310;
        }
        badge.setTextColor(fg);
        badge.setBackground(rounded(bg, dp(8), 0, 0));
        row.addView(badge, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(dp(11));
        row.addView(texts, tp);

        TextView name = new TextView(this);
        String p = item.path;
        int slash = p.lastIndexOf('/');
        String baseName = slash >= 0 ? p.substring(slash + 1) : p;
        String dir = slash >= 0 ? p.substring(0, slash) : "";
        name.setText(baseName);
        name.setTextColor(COLOR_TEXT);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);

        TextView sub = new TextView(this);
        String label = item.stateLabel();
        if (item.origPath != null && !item.origPath.isEmpty() && !item.origPath.equals(item.path)) {
            label += " ← " + item.origPath;
        } else if (!dir.isEmpty()) {
            label = dir + "  •  " + label;
        }
        sub.setText(label);
        sub.setTextColor(COLOR_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(2);
        texts.addView(sub, sp);

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_gh_chevron);
        chevron.setColorFilter(COLOR_MUTED);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> showFileActions(item));
        return row;
    }

    private void showFileActions(final GitService.StatusItem item) {
        final List<String> labels = new ArrayList<>();
        final List<Integer> codes = new ArrayList<>();
        if (item.staged()) {
            labels.add("View staged diff");
            codes.add(ACTION_DIFF_STAGED);
        }
        if (item.hasUnstaged() || item.untracked() || item.conflict()) {
            labels.add(item.untracked() ? "Preview file" : "View unstaged diff");
            codes.add(ACTION_DIFF_UNSTAGED);
        }
        File disk = new File(repoRoot, item.path);
        if (disk.isFile()) {
            labels.add("Edit file");
            codes.add(ACTION_EDIT);
        }
        if (item.hasUnstaged() || item.untracked() || item.conflict()) {
            labels.add(item.conflict() ? "Mark resolved (stage)" : "Stage file");
            codes.add(ACTION_STAGE);
        }
        if (item.staged()) {
            labels.add("Unstage file");
            codes.add(ACTION_UNSTAGE);
        }
        labels.add(item.untracked() ? "Delete file" : "Discard changes");
        codes.add(ACTION_DISCARD);
        labels.add("Copy relative path");
        codes.add(ACTION_COPY);

        new AlertDialog.Builder(this)
                .setTitle(item.path)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    int code = codes.get(which);
                    switch (code) {
                        case ACTION_DIFF_STAGED:
                            openDiff(item, true);
                            break;
                        case ACTION_DIFF_UNSTAGED:
                            openDiff(item, false);
                            break;
                        case ACTION_EDIT:
                            openEditor(new File(repoRoot, item.path));
                            break;
                        case ACTION_STAGE:
                            doStage(item);
                            break;
                        case ACTION_UNSTAGE:
                            doUnstage(item);
                            break;
                        case ACTION_DISCARD:
                            confirmDiscard(item);
                            break;
                        case ACTION_COPY:
                            copyText("Path copied", item.path);
                            break;
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void openDiff(GitService.StatusItem item, boolean staged) {
        Intent intent = new Intent(this, GitDiffActivity.class);
        intent.putExtra(GitDiffActivity.EXTRA_ROOT, repoRoot);
        intent.putExtra(GitDiffActivity.EXTRA_PATH, item.path);
        intent.putExtra(GitDiffActivity.EXTRA_STAGED, staged);
        intent.putExtra(GitDiffActivity.EXTRA_UNTRACKED, item.untracked());
        intent.putExtra(GitDiffActivity.EXTRA_CAN_STAGED, item.staged());
        intent.putExtra(GitDiffActivity.EXTRA_CAN_UNSTAGED,
                item.hasUnstaged() || item.untracked() || item.conflict());
        startActivity(intent);
    }

    private void openCommitDiff(GitService.Commit commit) {
        Intent intent = new Intent(this, GitDiffActivity.class);
        intent.putExtra(GitDiffActivity.EXTRA_ROOT, repoRoot);
        intent.putExtra(GitDiffActivity.EXTRA_COMMIT, commit.hash);
        intent.putExtra(GitDiffActivity.EXTRA_TITLE, "Commit " + commit.shortHash);
        startActivity(intent);
    }

    private void openEditor(File file) {
        Intent intent = new Intent(this, GitEditorActivity.class);
        intent.putExtra(GitEditorActivity.EXTRA_ROOT, repoRoot);
        intent.putExtra(GitEditorActivity.EXTRA_PATH, file.getAbsolutePath());
        startActivityForResult(intent, REQUEST_EDIT_FILE);
    }

    private void doStage(GitService.StatusItem item) {
        if (guardBusy() || repoRoot == null) return;
        final GitService.StatusItem selected = item;
        runAction("Stage " + new File(item.path).getName(),
                () -> GitService.stage(repoRoot, selected), null, false, null);
    }

    private void doUnstage(GitService.StatusItem item) {
        if (guardBusy() || repoRoot == null) return;
        final GitService.StatusItem selected = item;
        runAction("Unstage " + new File(item.path).getName(),
                () -> GitService.unstage(repoRoot, selected), null, false, null);
    }

    private void doStageAll() {
        if (guardBusy() || repoRoot == null) return;
        runAction("Stage all changes", () -> GitService.stageAll(repoRoot), null, false, null);
    }

    private void doUnstageAll() {
        if (guardBusy() || repoRoot == null) return;
        runAction("Unstage all changes", () -> GitService.unstageAll(repoRoot), null, false, null);
    }

    private void confirmDiscard(final GitService.StatusItem item) {
        if (guardBusy() || repoRoot == null) return;
        String message = item.untracked()
                ? "Delete the untracked file " + item.path + "? This cannot be undone."
                : "Discard all staged and unstaged changes to " + item.path + "? This cannot be undone.";
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(item.untracked() ? "Delete file?" : "Discard changes?")
                .setMessage(message)
                .setPositiveButton(item.untracked() ? "Delete" : "Discard", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(COLOR_RED);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (guardBusy()) return;
            final GitService.StatusItem selected = item;
            final boolean hasHead = repoInfo != null && repoInfo.hasHead;
            dialog.dismiss();
            final String root = repoRoot;
            final int epoch = repoEpoch;
            runAction(item.untracked() ? "Delete file" : "Discard changes",
                    () -> GitService.discard(root, selected, hasHead),
                    item.untracked() ? "Deleted " + new File(item.path).getName() : "Discarded changes",
                    false, null);
        });
    }

    // ------------------------------------------------------------ commit / identity

    private void openCommitDialog() {
        if (guardBusy() || repoRoot == null) return;
        if (statusItems.isEmpty()) {
            Toast.makeText(this, "Nothing to commit", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isEmpty(userName) || isEmpty(userEmail)) {
            showIdentityDialog(true);
            return;
        }
        final boolean hasStaged = repoInfo != null && repoInfo.stagedCount > 0;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(makeDialogLabel("SUMMARY"));
        final EditText summaryInput = makeInput("", "Commit summary", true);
        body.addView(summaryInput);

        LinearLayout.LayoutParams gap1 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap1.topMargin = dp(12);
        body.addView(makeDialogLabel("DESCRIPTION (OPTIONAL)"), gap1);
        final EditText descriptionInput = makeInput("", "More details about this change", false);
        descriptionInput.setMinLines(3);
        descriptionInput.setGravity(Gravity.TOP | Gravity.START);
        body.addView(descriptionInput);

        final CheckBox stageAll = new CheckBox(this);
        stageAll.setText("Stage all changes before committing");
        stageAll.setTextColor(COLOR_TEXT);
        stageAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        stageAll.setChecked(!hasStaged);
        stageAll.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
        LinearLayout.LayoutParams cbParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbParams.topMargin = dp(10);
        body.addView(stageAll, cbParams);

        TextView info = new TextView(this);
        info.setText((repoInfo == null ? 0 : repoInfo.stagedCount) + " staged • "
                + (repoInfo == null ? 0 : repoInfo.unstagedCount) + " unstaged • "
                + "author: " + userName + " <" + userEmail + ">");
        info.setTextColor(COLOR_MUTED);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        info.setLineSpacing(0f, 1.12f);
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        infoParams.topMargin = dp(8);
        body.addView(info, infoParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Commit changes")
                .setView(wrapDialogView(body))
                .setPositiveButton("Commit", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String summary = summaryInput.getText().toString().trim();
            if (summary.isEmpty()) {
                Toast.makeText(this, "Enter a commit summary", Toast.LENGTH_SHORT).show();
                return;
            }
            if (guardBusy()) return;
            dialog.dismiss();
            String description = descriptionInput.getText().toString().trim();
            String message = description.isEmpty() ? summary : summary + "\n\n" + description;
            doCommit(message, stageAll.isChecked());
        });
        focusDialogInput(dialog, summaryInput);
    }

    private void showIdentityDialog(final boolean thenCommit) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(makeDialogLabel("GIT AUTHOR NAME"));
        final EditText nameInput = makeInput(userName == null ? "" : userName, "Your name", true);
        body.addView(nameInput);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(12);
        body.addView(makeDialogLabel("GIT AUTHOR EMAIL"), gap);
        String emailInitial = userEmail;
        if (isEmpty(emailInitial) && authInfo != null && authInfo.account != null) {
            emailInitial = authInfo.account + "@users.noreply.github.com";
        }
        final EditText emailInput = makeInput(emailInitial == null ? "" : emailInitial,
                "you@example.com", true);
        body.addView(emailInput);
        TextView hint = new TextView(this);
        hint.setText("Saved locally in this repository's .git/config.");
        hint.setTextColor(COLOR_MUTED);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(10);
        body.addView(hint, hp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Set Git identity")
                .setView(wrapDialogView(body))
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String name = nameInput.getText().toString().trim();
            final String email = emailInput.getText().toString().trim();
            if (name.isEmpty() || email.isEmpty() || !email.contains("@")) {
                Toast.makeText(this, "Enter a name and a valid email", Toast.LENGTH_SHORT).show();
                return;
            }
            if (guardBusy()) return;
            dialog.dismiss();
            final String root = repoRoot;
            final int epoch = repoEpoch;
            runTask("Saving Git identity", () -> {
                TermuxShell.Result result = GitService.setIdentity(root, name, email);
                if (!result.ok()) throw new IOException(result.failureText());
                return GitService.loadSnapshot(root);
            }, snapshot -> {
                if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
                applySnapshot(snapshot, false);
                if (thenCommit) openCommitDialog();
            }, message -> {
                if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                    showError("Could not save identity", message);
                }
            });
        });
        focusDialogInput(dialog, nameInput);
    }

    private void doCommit(final String message, final boolean stageAllFirst) {
        if (guardBusy() || repoRoot == null) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        runTask("Committing", () -> {
            if (stageAllFirst) {
                TermuxShell.Result add = GitService.stageAll(root);
                if (!add.ok()) throw new IOException(add.failureText());
            }
            TermuxShell.Result commit = GitService.commit(root, message);
            if (!commit.ok()) throw new IOException(commit.failureText());
            GitService.RepoSnapshot snapshot = GitService.loadSnapshot(root);
            return new ActionOutcome(snapshot, commit.outputTrimmed());
        }, outcome -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            applySnapshot(outcome.snapshot, false);
            Toast.makeText(this, "Committed", Toast.LENGTH_SHORT).show();
            askPushAfterCommit();
        }, err -> {
            if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                showError("Commit failed", err);
            }
        });
    }

    private void askPushAfterCommit() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Commit created")
                .setMessage("Push the current branch to origin now?")
                .setPositiveButton("Push", (d, w) -> doPush())
                .setNegativeButton("Not now", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(COLOR_ACCENT);
    }

    // ------------------------------------------------------------ history tab

    private View buildHistoryView() {
        ScrollView scroll = makePageScroll();
        LinearLayout page = makePage();

        TextView heading = new TextView(this);
        heading.setText(repoInfo != null && !repoInfo.detached
                ? "Commits on " + repoInfo.branch : "Commit history");
        heading.setTextColor(COLOR_TEXT);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16f));
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(heading);

        TextView subtitle = new TextView(this);
        subtitle.setText("Most recent " + commits.size() + (commits.size() == 1 ? " commit" : " commits")
                + " • tap to view the full diff");
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        subtitle.setPadding(0, dp(4), 0, dp(10));
        page.addView(subtitle);

        if (commits.isEmpty()) {
            page.addView(makeEmptyCard(R.drawable.ic_gh_branch, COLOR_MUTED,
                    "No commits yet",
                    "Create or edit a file in the Files tab, then stage and commit it from Changes."));
            scroll.addView(page, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scroll;
        }

        for (final GitService.Commit commit : commits) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(13), dp(11), dp(11), dp(11));
            row.setBackground(rounded(COLOR_SURFACE, dp(12), COLOR_BORDER, dp(1)));
            row.setClickable(true);
            row.setFocusable(true);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView hash = new TextView(this);
            hash.setText(commit.shortHash);
            hash.setTextColor(COLOR_ACCENT);
            hash.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
            hash.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            top.addView(hash);

            TextView date = new TextView(this);
            date.setText(commit.date);
            date.setTextColor(COLOR_MUTED);
            date.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            date.setGravity(Gravity.END);
            top.addView(date, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(top);

            TextView subject = new TextView(this);
            subject.setText(commit.subject);
            subject.setTextColor(COLOR_TEXT);
            subject.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
            subject.setTypeface(Typeface.DEFAULT_BOLD);
            subject.setMaxLines(2);
            subject.setEllipsize(TextUtils.TruncateAt.END);
            subject.setLineSpacing(0f, 1.1f);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sp.topMargin = dp(4);
            row.addView(subject, sp);

            TextView author = new TextView(this);
            author.setText(commit.author);
            author.setTextColor(COLOR_MUTED);
            author.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            author.setPadding(0, dp(3), 0, 0);
            row.addView(author);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            row.setLayoutParams(lp);
            row.setOnClickListener(v -> openCommitDiff(commit));
            page.addView(row);
        }
        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    // ------------------------------------------------------------ GitHub tab

    private View buildGithubView() {
        ScrollView scroll = makePageScroll();
        LinearLayout page = makePage();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout segmented = new LinearLayout(this);
        segmented.setOrientation(LinearLayout.HORIZONTAL);
        segmented.setPadding(dp(3), dp(3), dp(3), dp(3));
        segmented.setBackground(rounded(COLOR_SURFACE_2, dp(11), COLOR_BORDER, dp(1)));
        TextView prTab = makeSegment("PULL REQUESTS", githubMode == 0, v -> switchGithubMode(0));
        TextView issueTab = makeSegment("ISSUES", githubMode == 1, v -> switchGithubMode(1));
        segmented.addView(prTab);
        segmented.addView(issueTab);
        topRow.addView(segmented, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView newPr = makePillButton("NEW PR", true, v -> openNewPrDialog());
        newPr.setAlpha(repoInfo != null && repoInfo.repoSlug != null ? 1f : 0.42f);
        LinearLayout.LayoutParams npp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        npp.setMarginStart(dp(8));
        topRow.addView(newPr, npp);
        page.addView(topRow);

        if (repoInfo == null || repoInfo.repoSlug == null) {
            LinearLayout card = makeCard();
            TextView title = new TextView(this);
            title.setText("No GitHub remote");
            title.setTextColor(COLOR_TEXT);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15f));
            title.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(title);
            TextView body = new TextView(this);
            body.setText(repoInfo != null && repoInfo.remoteUrl != null
                    ? "The current remote is not a github.com repository:\n" + repoInfo.remoteUrl
                    : "This repository has no remote named origin. Add a GitHub remote to list pull requests and issues.");
            body.setTextColor(COLOR_MUTED);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
            body.setLineSpacing(0f, 1.15f);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(6);
            card.addView(body, bp);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cp.topMargin = dp(12);
            page.addView(card, cp);
            scroll.addView(page, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scroll;
        }

        boolean loading = githubLoading && githubLoadMode == githubMode;
        String error = githubMode == 0 ? prError : issueError;
        boolean loaded = githubMode == 0 ? prsLoaded : issuesLoaded;

        TextView meta = new TextView(this);
        meta.setText("Repository: " + repoInfo.repoSlug + "  •  using gh");
        meta.setTextColor(COLOR_MUTED);
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        meta.setPadding(0, dp(10), 0, dp(8));
        page.addView(meta);

        if (loading && !loaded) {
            LinearLayout loadingCard = makeCard();
            loadingCard.setOrientation(LinearLayout.HORIZONTAL);
            loadingCard.setGravity(Gravity.CENTER_VERTICAL);
            ProgressBar progress = new ProgressBar(this);
            progress.setIndeterminate(true);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                progress.setIndeterminateTintList(ColorStateList.valueOf(COLOR_ACCENT));
            }
            loadingCard.addView(progress, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView text = new TextView(this);
            text.setText(githubMode == 0 ? "Loading open pull requests with gh…" : "Loading open issues with gh…");
            text.setTextColor(COLOR_MUTED);
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tp.setMarginStart(dp(10));
            loadingCard.addView(text, tp);
            page.addView(loadingCard);
        } else if (error != null && !loaded) {
            LinearLayout card = makeCard();
            card.setBackground(rounded(COLOR_SURFACE, dp(13), COLOR_RED, dp(1)));
            TextView title = new TextView(this);
            title.setText(githubMode == 0 ? "Could not load pull requests" : "Could not load issues");
            title.setTextColor(COLOR_RED);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
            title.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(title);
            TextView body = new TextView(this);
            body.setText(error);
            body.setTextColor(COLOR_MUTED);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
            body.setTypeface(Typeface.MONOSPACE);
            body.setLineSpacing(0f, 1.12f);
            body.setMaxLines(12);
            body.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(6);
            card.addView(body, bp);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ap.topMargin = dp(10);
            card.addView(actions, ap);
            actions.addView(makePillButton("RETRY", false, v -> {
                if (repoRoot == null) return;
                if (githubMode == 0) prError = null; else issueError = null;
                loadGithubCurrent(true);
            }));
            addPillSpacing(actions);
            actions.addView(makePillButton("CHECK GH AUTH", false, v -> showAuthStatusDialog()));
            page.addView(card);
        } else {
            if (githubMode == 0) {
                if (prs.isEmpty()) {
                    page.addView(makeEmptyCard(R.drawable.ic_gh_branch, COLOR_GREEN,
                            "No open pull requests",
                            "Create one from a feature branch with the New PR button."));
                } else {
                    for (final GitService.PrItem pr : prs) page.addView(makePrRow(pr));
                }
            } else {
                if (issues.isEmpty()) {
                    page.addView(makeEmptyCard(R.drawable.ic_gh_alert, COLOR_GREEN,
                            "No open issues",
                            "Open issues from this repository will appear here."));
                } else {
                    for (final GitService.IssueItem issue : issues) page.addView(makeIssueRow(issue));
                }
            }
        }

        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private TextView makeSegment(String label, boolean selected, View.OnClickListener listener) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLetterSpacing(0.03f);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setPadding(dp(11), dp(7), dp(11), dp(7));
        if (selected) {
            view.setTextColor(0xFF0D1117);
            view.setBackground(rounded(COLOR_ACCENT, dp(8), 0, 0));
        } else {
            view.setTextColor(COLOR_MUTED);
            view.setBackgroundColor(Color.TRANSPARENT);
        }
        view.setOnClickListener(listener);
        return view;
    }

    private void switchGithubMode(int mode) {
        if (githubMode == mode) return;
        githubMode = mode;
        cancelGithubLoad();
        renderContent();
        loadGithubCurrent(false);
    }

    private void loadGithubCurrent(boolean force) {
        if (repoRoot == null || repoInfo == null || repoInfo.repoSlug == null) return;
        final int mode = githubMode;
        if (!force) {
            if (mode == 0 && prsLoaded) return;
            if (mode == 1 && issuesLoaded) return;
        }
        if (githubLoading && githubLoadMode == mode) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        final int generation = ++githubLoadGeneration;
        githubLoading = true;
        githubLoadMode = mode;
        if (mode == 0) prError = null; else issueError = null;
        if (selectedTab == TAB_GITHUB) renderContent();

        executor.execute(() -> {
            List<GitService.PrItem> loadedPrs = null;
            List<GitService.IssueItem> loadedIssues = null;
            String error = null;
            try {
                if (mode == 0) loadedPrs = GitService.listPrs(root);
                else loadedIssues = GitService.listIssues(root);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final List<GitService.PrItem> finalPrs = loadedPrs;
            final List<GitService.IssueItem> finalIssues = loadedIssues;
            final String finalError = error;
            mainHandler.post(() -> {
                if (destroyed || generation != githubLoadGeneration || epoch != repoEpoch
                        || repoRoot == null || !repoRoot.equals(root)) {
                    return;
                }
                githubLoading = false;
                githubLoadMode = -1;
                if (mode == 0) {
                    if (finalError != null) {
                        prError = finalError;
                    } else {
                        prs = finalPrs == null ? new ArrayList<>() : finalPrs;
                        prsLoaded = true;
                        prError = null;
                    }
                } else {
                    if (finalError != null) {
                        issueError = finalError;
                    } else {
                        issues = finalIssues == null ? new ArrayList<>() : finalIssues;
                        issuesLoaded = true;
                        issueError = null;
                    }
                }
                if (selectedTab == TAB_GITHUB && githubMode == mode) renderContent();
            });
        });
    }

    private View makePrRow(final GitService.PrItem pr) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), dp(11), dp(10), dp(11));
        row.setBackground(rounded(COLOR_SURFACE, dp(12), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        TextView number = new TextView(this);
        number.setText("#" + pr.number);
        number.setTextColor(COLOR_ACCENT);
        number.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        number.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        row.addView(number, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(dp(10));
        row.addView(texts, tp);

        TextView title = new TextView(this);
        title.setText(pr.title);
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);

        StringBuilder sub = new StringBuilder();
        sub.append('@').append(pr.author);
        if (!pr.headRef.isEmpty()) sub.append("  •  ").append(pr.headRef);
        if (pr.draft) sub.append("  •  DRAFT");
        if (!pr.updatedAt.isEmpty()) sub.append("  •  ").append(pr.updatedAt);
        if ("CHANGES_REQUESTED".equals(pr.reviewDecision)) sub.append("  •  changes requested");
        else if ("APPROVED".equals(pr.reviewDecision)) sub.append("  •  approved");
        TextView subtitle = new TextView(this);
        subtitle.setText(sub);
        subtitle.setTextColor(pr.draft ? COLOR_WARNING : COLOR_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(3);
        texts.addView(subtitle, sp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> showPrActions(pr));
        return row;
    }

    private View makeIssueRow(final GitService.IssueItem issue) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), dp(11), dp(10), dp(11));
        row.setBackground(rounded(COLOR_SURFACE, dp(12), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        TextView number = new TextView(this);
        number.setText("#" + issue.number);
        number.setTextColor(COLOR_PURPLE);
        number.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        number.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        row.addView(number, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(dp(10));
        row.addView(texts, tp);

        TextView title = new TextView(this);
        title.setText(issue.title);
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);

        StringBuilder sub = new StringBuilder();
        sub.append('@').append(issue.author);
        if (issue.labels != null && !issue.labels.isEmpty()) sub.append("  •  ").append(issue.labels);
        if (!issue.updatedAt.isEmpty()) sub.append("  •  ").append(issue.updatedAt);
        TextView subtitle = new TextView(this);
        subtitle.setText(sub);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(3);
        texts.addView(subtitle, sp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> showIssueActions(issue));
        return row;
    }

    private void showPrActions(final GitService.PrItem pr) {
        String[] items = {"Open on GitHub", "Checkout PR in this repository", "Copy PR URL"};
        new AlertDialog.Builder(this)
                .setTitle("#" + pr.number + "  " + pr.title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        if (pr.url != null && !pr.url.isEmpty()) openUrl(pr.url);
                    } else if (which == 1) {
                        confirmCheckoutPr(pr);
                    } else {
                        copyText("PR URL copied", pr.url);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showIssueActions(final GitService.IssueItem issue) {
        String[] items = {"Open on GitHub", "Copy issue URL"};
        new AlertDialog.Builder(this)
                .setTitle("#" + issue.number + "  " + issue.title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        if (issue.url != null && !issue.url.isEmpty()) openUrl(issue.url);
                    } else {
                        copyText("Issue URL copied", issue.url);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void confirmCheckoutPr(final GitService.PrItem pr) {
        if (guardBusy() || repoRoot == null) return;
        String message = "Check out pull request #" + pr.number + " with gh pr checkout?";
        if (repoInfo != null && repoInfo.dirtyCount > 0) {
            message += "\n\nYou have uncommitted changes. Checkout may fail or carry them across branches.";
        }
        new AlertDialog.Builder(this)
                .setTitle("Checkout PR #" + pr.number)
                .setMessage(message)
                .setPositiveButton("Checkout", (d, w) -> {
                    if (guardBusy()) return;
                    runAction("Checkout PR #" + pr.number,
                            () -> GitService.checkoutPr(repoRoot, pr.number),
                            "Checked out PR #" + pr.number, false, () -> {
                                cancelGithubLoad();
                                prsLoaded = false;
                                issuesLoaded = false;
                                if (repoRoot != null) browseDir = new File(repoRoot);
                                renderAll();
                                if (selectedTab == TAB_GITHUB) loadGithubCurrent(true);
                            });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openNewPrDialog() {
        if (guardBusy() || repoRoot == null || repoInfo == null) return;
        if (repoInfo.repoSlug == null) {
            showInfo("No GitHub remote", "Add a github.com remote before creating a pull request.");
            return;
        }
        if (repoInfo.detached || "HEAD".equals(repoInfo.branch)) {
            new AlertDialog.Builder(this)
                    .setTitle("Switch to a branch first")
                    .setMessage("Pull requests are created from a branch. Detached HEAD cannot be used as a PR head.")
                    .setPositiveButton("Branches", (d, w) -> showBranchesDialog())
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        if (repoInfo.branch.equals(repoInfo.defaultBranch)) {
            new AlertDialog.Builder(this)
                    .setTitle("Create a feature branch first")
                    .setMessage("You are on " + repoInfo.branch + ", which is the repository's default branch. "
                            + "Switch to or create a feature branch before opening a pull request.")
                    .setPositiveButton("New branch", (d, w) -> showNewBranchDialog())
                    .setNeutralButton("Branches", (d, w) -> showBranchesDialog())
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        showNewPrFormDialog();
    }

    private void showNewPrFormDialog() {
        final String head = repoInfo.branch;
        final String defaultBase = isEmpty(repoInfo.defaultBranch) ? "main" : repoInfo.defaultBranch;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView context = new TextView(this);
        context.setText("@".concat(repoInfo.repoSlug) + "  •  " + head + " → " + defaultBase);
        context.setTextColor(COLOR_MUTED);
        context.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
        context.setTypeface(Typeface.MONOSPACE);
        context.setPadding(0, 0, 0, dp(10));
        body.addView(context);

        body.addView(makeDialogLabel("TITLE"));
        final EditText titleInput = makeInput("", "Pull request title", true);
        body.addView(titleInput);

        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(12);
        body.addView(makeDialogLabel("DESCRIPTION (OPTIONAL)"), gap);
        final EditText descriptionInput = makeInput("", "Describe the change", false);
        descriptionInput.setMinLines(3);
        descriptionInput.setGravity(Gravity.TOP | Gravity.START);
        body.addView(descriptionInput);

        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap2.topMargin = dp(12);
        body.addView(makeDialogLabel("BASE BRANCH"), gap2);
        final EditText baseInput = makeInput(defaultBase, "main", true);
        body.addView(baseInput);

        final CheckBox pushFirst = new CheckBox(this);
        pushFirst.setText("Push " + head + " to origin first");
        pushFirst.setTextColor(COLOR_TEXT);
        pushFirst.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        pushFirst.setChecked(!repoInfo.hasUpstream || repoInfo.ahead > 0);
        pushFirst.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
        LinearLayout.LayoutParams cbParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbParams.topMargin = dp(10);
        body.addView(pushFirst, cbParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Create pull request")
                .setView(wrapDialogView(body))
                .setPositiveButton("Create PR", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = titleInput.getText().toString().trim();
            String base = baseInput.getText().toString().trim();
            String bodyText = descriptionInput.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "Enter a title for the pull request", Toast.LENGTH_SHORT).show();
                return;
            }
            if (base.isEmpty()) {
                Toast.makeText(this, "Enter the base branch", Toast.LENGTH_SHORT).show();
                return;
            }
            if (base.equals(head)) {
                Toast.makeText(this, "Base branch must differ from " + head, Toast.LENGTH_SHORT).show();
                return;
            }
            if (guardBusy()) return;
            dialog.dismiss();
            doCreatePr(base, head, title, bodyText, pushFirst.isChecked());
        });
        focusDialogInput(dialog, titleInput);
    }

    private void doCreatePr(final String base, final String head, final String title,
                            final String description, final boolean pushFirst) {
        if (guardBusy() || repoRoot == null) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        final boolean hasUpstream = repoInfo != null && repoInfo.hasUpstream;
        runTask("Creating pull request", () -> {
            if (pushFirst) {
                TermuxShell.Result push = GitService.push(root, hasUpstream, head);
                if (!push.ok()) throw new IOException("Push failed:\n" + push.failureText());
            }
            TermuxShell.Result create = GitService.createPr(root, base, head, title, description);
            if (!create.ok()) throw new IOException(create.failureText());
            GitService.RepoSnapshot snapshot = GitService.loadSnapshot(root);
            return new ActionOutcome(snapshot, create.outputTrimmed());
        }, outcome -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            applySnapshot(outcome.snapshot, false);
            selectedTab = TAB_GITHUB;
            githubMode = 0;
            cancelGithubLoad();
            prsLoaded = false;
            issuesLoaded = false;
            renderAll();
            loadGithubCurrent(true);
            showPrCreatedDialog(outcome.output);
        }, message -> {
            if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                showError("Create pull request failed", message);
            }
        });
    }

    private void showPrCreatedDialog(String output) {
        Matcher matcher = Pattern.compile("https?://\\S+").matcher(output == null ? "" : output);
        String url = null;
        while (matcher.find()) url = matcher.group();
        String message = output == null || output.trim().isEmpty()
                ? "Pull request created." : output.trim();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Pull request created")
                .setMessage(message)
                .setNegativeButton("Close", null);
        if (url != null) {
            final String finalUrl = url;
            builder.setPositiveButton("Open on GitHub", (d, w) -> openUrl(finalUrl));
            builder.setNeutralButton("Copy URL", (d, w) -> copyText("PR URL copied", finalUrl));
        } else {
            builder.setPositiveButton("OK", null);
        }
        builder.show();
    }

    // ------------------------------------------------------------ releases tab

    private View buildReleasesView() {
        ScrollView scroll = makePageScroll();
        LinearLayout page = makePage();

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView heading = new TextView(this);
        heading.setText("Releases");
        heading.setTextColor(COLOR_TEXT);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16f));
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(heading, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView newRelease = makePillButton("NEW RELEASE", true, v -> openCreateReleaseDialog());
        newRelease.setAlpha(repoInfo != null && repoInfo.repoSlug != null ? 1f : 0.42f);
        topRow.addView(newRelease);
        page.addView(topRow);

        if (repoInfo == null || repoInfo.repoSlug == null) {
            LinearLayout card = makeCard();
            TextView title = new TextView(this);
            title.setText("No GitHub remote");
            title.setTextColor(COLOR_TEXT);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15f));
            title.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(title);
            TextView body = new TextView(this);
            body.setText(repoInfo != null && repoInfo.remoteUrl != null
                    ? "The current remote is not a github.com repository:\n" + repoInfo.remoteUrl
                    : "This repository has no remote named origin. Add a GitHub remote to view and create releases.");
            body.setTextColor(COLOR_MUTED);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
            body.setLineSpacing(0f, 1.15f);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(6);
            card.addView(body, bp);
            page.addView(card);
            scroll.addView(page, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scroll;
        }

        TextView meta = new TextView(this);
        meta.setText("Repository: " + repoInfo.repoSlug + "  •  using gh");
        meta.setTextColor(COLOR_MUTED);
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        meta.setPadding(0, dp(9), 0, dp(7));
        page.addView(meta);

        if (releasesLoading && !releasesLoaded) {
            LinearLayout loadingCard = makeCard();
            loadingCard.setOrientation(LinearLayout.HORIZONTAL);
            loadingCard.setGravity(Gravity.CENTER_VERTICAL);
            ProgressBar progress = new ProgressBar(this);
            progress.setIndeterminate(true);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                progress.setIndeterminateTintList(ColorStateList.valueOf(COLOR_ACCENT));
            }
            loadingCard.addView(progress, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView text = new TextView(this);
            text.setText("Loading releases with gh…");
            text.setTextColor(COLOR_MUTED);
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tp.setMarginStart(dp(10));
            loadingCard.addView(text, tp);
            page.addView(loadingCard);
        } else if (releasesError != null && !releasesLoaded) {
            LinearLayout card = makeCard();
            card.setBackground(rounded(COLOR_SURFACE, dp(13), COLOR_RED, dp(1)));
            TextView title = new TextView(this);
            title.setText("Could not load releases");
            title.setTextColor(COLOR_RED);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
            title.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(title);
            TextView body = new TextView(this);
            body.setText(releasesError);
            body.setTextColor(COLOR_MUTED);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
            body.setTypeface(Typeface.MONOSPACE);
            body.setLineSpacing(0f, 1.12f);
            body.setMaxLines(12);
            body.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(6);
            card.addView(body, bp);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ap.topMargin = dp(10);
            card.addView(actions, ap);
            actions.addView(makePillButton("RETRY", false, v -> loadReleases(true)));
            addPillSpacing(actions);
            actions.addView(makePillButton("CHECK GH AUTH", false, v -> showAuthStatusDialog()));
            page.addView(card);
        } else if (releases.isEmpty()) {
            page.addView(makeEmptyCard(R.drawable.ic_gh_branch, COLOR_MUTED,
                    "No releases yet",
                    "Create a release and select files from this repository or your device to upload as assets."));
        } else {
            for (final GitService.ReleaseItem release : releases) {
                page.addView(makeReleaseRow(release));
            }
        }

        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View makeReleaseRow(final GitService.ReleaseItem release) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(9), dp(11), dp(9));
        row.setBackground(rounded(COLOR_SURFACE, dp(12), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView tag = new TextView(this);
        tag.setText(isEmpty(release.tagName) ? "untagged" : release.tagName);
        tag.setTextColor(COLOR_ACCENT);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        tag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tag.setSingleLine(true);
        tag.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(tag, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView status = new TextView(this);
        int statusColor;
        int statusBg;
        if (release.draft) {
            status.setText("DRAFT");
            statusColor = COLOR_WARNING;
            statusBg = 0xFF2D2310;
        } else if (release.prerelease) {
            status.setText("PRE-RELEASE");
            statusColor = COLOR_PURPLE;
            statusBg = 0xFF2A1D3D;
        } else {
            status.setText("PUBLISHED");
            statusColor = COLOR_GREEN;
            statusBg = 0xFF102A1B;
        }
        status.setTextColor(statusColor);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10f));
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setLetterSpacing(0.03f);
        status.setPadding(dp(7), dp(3), dp(7), dp(3));
        status.setBackground(rounded(statusBg, dp(6), 0, 0));
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusParams.setMarginStart(dp(8));
        top.addView(status, statusParams);
        row.addView(top);

        String displayName = release.displayName();
        if (!isEmpty(displayName) && !displayName.equals(release.tagName)) {
            TextView title = new TextView(this);
            title.setText(displayName);
            title.setTextColor(COLOR_TEXT);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tp.topMargin = dp(3);
            row.addView(title, tp);
        }

        StringBuilder sub = new StringBuilder();
        if (!isEmpty(release.author)) sub.append('@').append(release.author);
        if (!isEmpty(release.dateLabel())) {
            if (sub.length() > 0) sub.append("  •  ");
            sub.append(release.dateLabel());
        }
        if (sub.length() > 0) sub.append("  •  ");
        sub.append(release.assets.size())
                .append(release.assets.size() == 1 ? " asset" : " assets");
        long totalAssetBytes = 0L;
        for (GitService.ReleaseAsset asset : release.assets) {
            totalAssetBytes += Math.max(0L, asset.size);
        }
        if (totalAssetBytes > 0) sub.append(" (").append(formatSize(totalAssetBytes)).append(')');
        TextView subtitle = new TextView(this);
        subtitle.setText(sub);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dp(3);
        row.addView(subtitle, subtitleParams);

        if (!release.assets.isEmpty()) {
            StringBuilder names = new StringBuilder();
            int limit = Math.min(release.assets.size(), 3);
            for (int i = 0; i < limit; i++) {
                if (i > 0) names.append(", ");
                names.append(release.assets.get(i).name);
            }
            if (release.assets.size() > limit) {
                names.append(" +").append(release.assets.size() - limit).append(" more");
            }
            TextView assetNames = new TextView(this);
            assetNames.setText(names);
            assetNames.setTextColor(COLOR_MUTED);
            assetNames.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
            assetNames.setTypeface(Typeface.MONOSPACE);
            assetNames.setSingleLine(true);
            assetNames.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            np.topMargin = dp(2);
            row.addView(assetNames, np);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> showReleaseActions(release));
        return row;
    }

    private void loadReleases(boolean force) {
        if (repoRoot == null || repoInfo == null || isEmpty(repoInfo.repoSlug)) return;
        if (!force && releasesLoaded) return;
        final String root = repoRoot;
        final String slug = repoInfo.repoSlug;
        final int epoch = repoEpoch;
        final int generation = ++releasesLoadGeneration;
        releasesLoading = true;
        releasesError = null;
        if (selectedTab == TAB_RELEASES) renderContent();

        executor.execute(() -> {
            List<GitService.ReleaseItem> loaded = null;
            String error = null;
            try {
                loaded = GitService.listReleases(root, slug);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final List<GitService.ReleaseItem> finalLoaded = loaded;
            final String finalError = error;
            mainHandler.post(() -> {
                if (destroyed || generation != releasesLoadGeneration || epoch != repoEpoch
                        || repoRoot == null || !repoRoot.equals(root)) {
                    return;
                }
                releasesLoading = false;
                if (finalError != null) {
                    releasesError = finalError;
                } else {
                    releases = finalLoaded == null ? new ArrayList<>() : finalLoaded;
                    releasesLoaded = true;
                    releasesError = null;
                }
                if (selectedTab == TAB_RELEASES) renderContent();
            });
        });
    }

    private void showReleaseActions(final GitService.ReleaseItem release) {
        final List<String> labels = new ArrayList<>();
        final List<String> actions = new ArrayList<>();
        labels.add("Upload files to this release…");
        actions.add("upload");
        if (!isEmpty(release.body)) {
            labels.add("View release notes");
            actions.add("notes");
        }
        if (!isEmpty(release.url)) {
            labels.add("Open on GitHub");
            actions.add("open");
            labels.add("Copy release URL");
            actions.add("copyurl");
        }
        labels.add("Copy tag name");
        actions.add("copytag");
        new AlertDialog.Builder(this)
                .setTitle(release.tagName)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String action = actions.get(which);
                    if (action.equals("upload")) {
                        showUploadReleaseDialog(release);
                    } else if (action.equals("notes")) {
                        showTextDialog(release.displayName(),
                                isEmpty(release.body) ? "No release notes." : release.body, true);
                    } else if (action.equals("open")) {
                        openUrl(release.url);
                    } else if (action.equals("copyurl")) {
                        copyText("Release URL copied", release.url);
                    } else if (action.equals("copytag")) {
                        copyText("Tag copied", release.tagName);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void openCreateReleaseDialog() {
        if (guardBusy() || repoRoot == null || repoInfo == null) return;
        if (isEmpty(repoInfo.repoSlug)) {
            showInfo("No GitHub remote", "Add a github.com remote before creating a release.");
            return;
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView context = new TextView(this);
        context.setText("@" + repoInfo.repoSlug
                + (isEmpty(repoInfo.branch) ? "" : "  •  " + repoInfo.branch));
        context.setTextColor(COLOR_MUTED);
        context.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        context.setTypeface(Typeface.MONOSPACE);
        context.setPadding(0, 0, 0, dp(8));
        body.addView(context);

        body.addView(makeDialogLabel("TAG"));
        final EditText tagInput = makeInput("", "v1.2.3", true);
        body.addView(tagInput);

        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(10);
        body.addView(makeDialogLabel("TITLE (OPTIONAL)"), gap);
        final EditText titleInput = makeInput("", "Defaults to the tag name", true);
        body.addView(titleInput);

        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap2.topMargin = dp(10);
        body.addView(makeDialogLabel("RELEASE NOTES (OPTIONAL)"), gap2);
        final EditText notesInput = makeInput("", "Describe this release", false);
        notesInput.setMinLines(2);
        notesInput.setMaxLines(5);
        notesInput.setGravity(Gravity.TOP | Gravity.START);
        body.addView(notesInput);

        LinearLayout.LayoutParams gap3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap3.topMargin = dp(10);
        body.addView(makeDialogLabel("TARGET BRANCH OR COMMIT (OPTIONAL)"), gap3);
        final EditText targetInput = makeInput(
                repoInfo.detached ? "" : repoInfo.branch,
                "Defaults to GitHub's default branch", true);
        body.addView(targetInput);

        LinearLayout flags = new LinearLayout(this);
        flags.setOrientation(LinearLayout.HORIZONTAL);
        final CheckBox draftBox = makeFormCheckBox("Draft", false);
        final CheckBox prereleaseBox = makeFormCheckBox("Pre-release", false);
        flags.addView(draftBox);
        flags.addView(prereleaseBox);
        LinearLayout.LayoutParams flagParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flagParams.topMargin = dp(6);
        body.addView(flags, flagParams);

        LinearLayout.LayoutParams filesLabelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        filesLabelParams.topMargin = dp(8);
        body.addView(makeDialogLabel("RELEASE FILES (ASSETS)"), filesLabelParams);
        final ReleaseFilePanel filePanel = new ReleaseFilePanel();
        filePanel.attach(body);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("New release")
                .setView(wrapScrollableDialogView(body))
                .setPositiveButton("Create release", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String tag = tagInput.getText().toString().trim();
            if (!isValidReleaseTag(tag)) {
                Toast.makeText(this, "Enter a valid tag, for example v1.2.3", Toast.LENGTH_SHORT).show();
                return;
            }
            String title = titleInput.getText().toString().trim();
            String notes = notesInput.getText().toString();
            String target = targetInput.getText().toString().trim();
            boolean draft = draftBox.isChecked();
            boolean prerelease = prereleaseBox.isChecked();
            if (guardBusy()) return;
            dialog.dismiss();
            doCreateRelease(tag, title, notes, target, draft, prerelease,
                    new ArrayList<>(filePanel.files));
        });
        focusDialogInput(dialog, tagInput);
    }

    private void showUploadReleaseDialog(final GitService.ReleaseItem release) {
        if (guardBusy() || repoRoot == null) return;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView context = new TextView(this);
        context.setText("Upload assets to " + (isEmpty(release.displayName())
                ? release.tagName : release.displayName())
                + "  •  " + release.tagName);
        context.setTextColor(COLOR_MUTED);
        context.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        context.setLineSpacing(0f, 1.1f);
        context.setPadding(0, 0, 0, dp(8));
        body.addView(context);

        body.addView(makeDialogLabel("FILES TO UPLOAD"));
        final ReleaseFilePanel filePanel = new ReleaseFilePanel();
        filePanel.attach(body);

        final CheckBox clobberBox = makeFormCheckBox(
                "Overwrite existing assets with the same name", false);
        LinearLayout.LayoutParams clobberParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clobberParams.topMargin = dp(7);
        body.addView(clobberBox, clobberParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Upload release files")
                .setView(wrapScrollableDialogView(body))
                .setPositiveButton("Upload", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (filePanel.files.isEmpty()) {
                Toast.makeText(this, "Select at least one file to upload", Toast.LENGTH_SHORT).show();
                return;
            }
            if (guardBusy()) return;
            dialog.dismiss();
            doUploadReleaseAssets(release.tagName, new ArrayList<>(filePanel.files),
                    clobberBox.isChecked());
        });
    }

    private CheckBox makeFormCheckBox(String text, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setTextColor(COLOR_TEXT);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        box.setChecked(checked);
        box.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
        return box;
    }

    private void doCreateRelease(final String tag, final String title, final String notes,
                                 final String target, final boolean draft, final boolean prerelease,
                                 final List<String> files) {
        if (guardBusy() || repoRoot == null) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        runTask(draft ? "Creating draft release" : "Creating release", () -> {
            TermuxShell.Result result = GitService.createRelease(
                    root, tag, title, notes, target, draft, prerelease, files);
            if (!result.ok()) throw new IOException(result.failureText());
            return result;
        }, result -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            cleanupStagedReleaseFiles(files);
            selectedTab = TAB_RELEASES;
            cancelReleasesLoad();
            releasesLoaded = false;
            releasesError = null;
            renderAll();
            loadReleases(true);
            showReleaseCreatedDialog(tag, result.outputTrimmed());
        }, message -> {
            if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                showError("Create release failed", message);
            }
        });
    }

    private void showReleaseCreatedDialog(String tag, String output) {
        Matcher matcher = Pattern.compile("https?://\\S+").matcher(output == null ? "" : output);
        String foundUrl = null;
        while (matcher.find()) foundUrl = matcher.group();
        if (foundUrl == null && repoInfo != null && !isEmpty(repoInfo.repoSlug)) {
            foundUrl = "https://github.com/" + repoInfo.repoSlug + "/releases/tag/" + tag;
        }
        String message = isEmpty(output) ? "Release " + tag + " created." : output;
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Release created")
                .setMessage(message)
                .setNegativeButton("Close", null);
        if (foundUrl != null) {
            final String finalUrl = foundUrl;
            builder.setPositiveButton("Open on GitHub", (d, w) -> openUrl(finalUrl));
            builder.setNeutralButton("Copy URL", (d, w) -> copyText("Release URL copied", finalUrl));
        } else {
            builder.setPositiveButton("OK", null);
        }
        builder.show();
    }

    private void doUploadReleaseAssets(final String tag, final List<String> files,
                                       final boolean clobber) {
        if (guardBusy() || repoRoot == null) return;
        final String root = repoRoot;
        final int epoch = repoEpoch;
        runTask("Uploading release files", () -> {
            TermuxShell.Result result = GitService.uploadReleaseAssets(root, tag, files, clobber);
            if (!result.ok()) throw new IOException(result.failureText());
            return result;
        }, result -> {
            if (repoRoot == null || !repoRoot.equals(root) || epoch != repoEpoch) return;
            cleanupStagedReleaseFiles(files);
            selectedTab = TAB_RELEASES;
            cancelReleasesLoad();
            releasesLoaded = false;
            releasesError = null;
            renderAll();
            loadReleases(true);
            String output = result.outputTrimmed();
            showTextDialog("Upload complete",
                    isEmpty(output) ? "Uploaded " + files.size()
                            + (files.size() == 1 ? " file." : " files.") : output, true);
        }, message -> {
            if (repoRoot != null && repoRoot.equals(root) && epoch == repoEpoch) {
                showError("Upload failed", message);
            }
        });
    }

    private void launchReleaseRepoPicker(ReleaseFileSelectionCallback callback) {
        if (repoRoot == null) return;
        pendingReleaseFileSelection = callback;
        Intent intent = new Intent(this, ReleaseFilePickerActivity.class);
        intent.putExtra(ReleaseFilePickerActivity.EXTRA_ROOT, repoRoot);
        startActivityForResult(intent, REQUEST_PICK_RELEASE_REPO_FILES);
    }

    private void launchReleaseDevicePicker(ReleaseFileSelectionCallback callback) {
        pendingReleaseFileSelection = callback;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, REQUEST_PICK_RELEASE_DEVICE_FILES);
    }

    private List<String> stageDeviceReleaseFiles(List<Uri> uris) throws IOException {
        File batchDir = new File(new File(getCacheDir(), "release_assets"),
                String.valueOf(System.currentTimeMillis()));
        if (!batchDir.mkdirs() && !batchDir.isDirectory()) {
            throw new IOException("Could not create temporary release folder.");
        }
        List<String> staged = new ArrayList<>();
        int index = 0;
        for (Uri uri : uris) {
            index++;
            String displayName = queryDisplayName(uri);
            String assetName = sanitizeAssetName(displayName, index);
            File target = uniqueAssetFile(batchDir, assetName);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("Could not open " + assetName);
            try (InputStream input = in; OutputStream output = new FileOutputStream(target)) {
                byte[] buffer = new byte[32768];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }
            }
            staged.add(target.getAbsolutePath());
        }
        if (staged.isEmpty()) throw new IOException("No files were selected.");
        return staged;
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) return cursor.getString(column);
            }
        } catch (Exception ignored) {
            // Fall back to the last path segment.
        } finally {
            if (cursor != null) cursor.close();
        }
        String last = uri == null ? null : uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    private static String sanitizeAssetName(String name, int index) {
        String value = name == null ? "" : name;
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        if (slash >= 0) value = value.substring(slash + 1);
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            clean.append(Character.isISOControl(c) ? '_' : c);
        }
        value = clean.toString().trim();
        if (value.isEmpty() || value.equals(".") || value.equals("..")) {
            value = "asset-" + index;
        }
        if (value.length() > 180) value = value.substring(0, 180);
        return value;
    }

    private static File uniqueAssetFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) return candidate;
        String base = name;
        String extension = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }
        int suffix = 1;
        while (candidate.exists()) {
            candidate = new File(dir, base + "-" + suffix + extension);
            suffix++;
        }
        return candidate;
    }

    private void cleanupStagedReleaseFiles(List<String> files) {
        if (files == null || files.isEmpty()) return;
        File cacheRoot = new File(getCacheDir(), "release_assets");
        String prefix;
        try {
            prefix = cacheRoot.getCanonicalPath() + File.separator;
        } catch (IOException e) {
            return;
        }
        for (String path : files) {
            if (path == null) continue;
            File file = new File(path);
            String canonical;
            try {
                canonical = file.getCanonicalPath();
            } catch (IOException e) {
                continue;
            }
            if (!canonical.startsWith(prefix)) continue;
            if (file.delete()) {
                File parent = file.getParentFile();
                if (parent != null && parent.isDirectory()) {
                    File[] children = parent.listFiles();
                    if (children == null || children.length == 0) parent.delete();
                }
            }
        }
    }

    private static boolean isValidReleaseTag(String tag) {
        if (tag == null || tag.isEmpty() || tag.startsWith("-") || tag.endsWith("/")
                || tag.contains("..")) {
            return false;
        }
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)
                    || "~^:?*[\\".indexOf(c) >= 0) {
                return false;
            }
        }
        return true;
    }

    private View wrapScrollableDialogView(View view) {
        ScrollView scroll = new ScrollView(this);
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(dp(22), dp(8), dp(22), 0);
        frame.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        scroll.addView(frame, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private static String canonicalPath(File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException e) {
            return file.getAbsolutePath();
        }
    }

    private final class ReleaseFilePanel {
        final List<String> files = new ArrayList<>();
        LinearLayout listContainer;

        void attach(LinearLayout body) {
            listContainer = new LinearLayout(GitHubActivity.this);
            listContainer.setOrientation(LinearLayout.VERTICAL);
            body.addView(listContainer, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout buttons = new LinearLayout(GitHubActivity.this);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(7);
            body.addView(buttons, bp);
            buttons.addView(makePillButton("ADD FROM REPO", false, v -> {
                if (guardBusy()) return;
                launchReleaseRepoPicker(this::addFiles);
            }));
            addPillSpacing(buttons);
            buttons.addView(makePillButton("PICK FILES", false, v -> {
                if (guardBusy()) return;
                launchReleaseDevicePicker(this::addFiles);
            }));
            render();
        }

        void addFiles(List<String> paths) {
            if (paths == null) return;
            for (String path : paths) {
                if (path == null || path.trim().isEmpty()) continue;
                File file = new File(path);
                if (!file.isFile()) continue;
                String candidate = canonicalPath(file);
                boolean exists = false;
                for (String selected : files) {
                    if (canonicalPath(new File(selected)).equals(candidate)) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) files.add(file.getAbsolutePath());
            }
            render();
        }

        void render() {
            if (listContainer == null) return;
            listContainer.removeAllViews();
            if (files.isEmpty()) {
                TextView empty = new TextView(GitHubActivity.this);
                empty.setText("No files selected yet. Add files from this repository or pick files from your device.");
                empty.setTextColor(COLOR_MUTED);
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
                empty.setLineSpacing(0f, 1.12f);
                empty.setPadding(dp(10), dp(9), dp(10), dp(9));
                empty.setBackground(rounded(COLOR_SURFACE, dp(9), COLOR_BORDER, dp(1)));
                listContainer.addView(empty, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                return;
            }
            for (int i = 0; i < files.size(); i++) {
                final int removeIndex = i;
                final File file = new File(files.get(i));
                LinearLayout row = new LinearLayout(GitHubActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(8), dp(7), dp(7), dp(7));
                row.setBackground(rounded(COLOR_SURFACE_2, dp(8), COLOR_BORDER, dp(1)));

                ImageView icon = new ImageView(GitHubActivity.this);
                icon.setImageResource(R.drawable.ic_gh_file);
                icon.setColorFilter(file.isFile() ? COLOR_GREEN : COLOR_RED);
                row.addView(icon, new LinearLayout.LayoutParams(dp(17), dp(17)));

                LinearLayout texts = new LinearLayout(GitHubActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                tp.setMarginStart(dp(8));
                row.addView(texts, tp);

                TextView name = new TextView(GitHubActivity.this);
                name.setText(file.getName());
                name.setTextColor(COLOR_TEXT);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
                name.setTypeface(Typeface.DEFAULT_BOLD);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                texts.addView(name);

                TextView size = new TextView(GitHubActivity.this);
                size.setText(file.isFile() ? formatSize(file.length()) : "File is missing");
                size.setTextColor(file.isFile() ? COLOR_MUTED : COLOR_RED);
                size.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
                texts.addView(size);

                TextView remove = new TextView(GitHubActivity.this);
                remove.setText("REMOVE");
                remove.setTextColor(COLOR_RED);
                remove.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(9.5f));
                remove.setTypeface(Typeface.DEFAULT_BOLD);
                remove.setPadding(dp(7), dp(5), dp(4), dp(5));
                remove.setOnClickListener(v -> {
                    if (removeIndex >= 0 && removeIndex < files.size()) {
                        files.remove(removeIndex);
                        render();
                    }
                });
                row.addView(remove);

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(5);
                listContainer.addView(row, lp);
            }
        }
    }

    // ------------------------------------------------------------ files tab

    private View buildFilesView() {
        if (browseDir == null || !browseDir.isDirectory() || !isInsideRepo(browseDir)) {
            browseDir = new File(repoRoot);
        }
        ScrollView scroll = makePageScroll();
        LinearLayout page = makePage();

        LinearLayout pathRow = new LinearLayout(this);
        pathRow.setOrientation(LinearLayout.HORIZONTAL);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView pathView = new TextView(this);
        pathView.setText(displayRelativePath(browseDir));
        pathView.setTextColor(COLOR_TEXT);
        pathView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
        pathView.setTypeface(Typeface.MONOSPACE);
        pathView.setSingleLine(true);
        pathView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        pathRow.addView(pathView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final File currentDir = browseDir;
        final boolean atRoot = currentDir.equals(new File(repoRoot));
        TextView up = makePillButton("UP", false, v -> {
            if (atRoot) return;
            File parent = currentDir.getParentFile();
            if (parent != null && isInsideRepo(parent)) {
                browseDir = parent;
                renderContent();
            }
        });
        up.setAlpha(atRoot ? 0.42f : 1f);
        LinearLayout.LayoutParams upParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        upParams.setMarginStart(dp(8));
        pathRow.addView(up, upParams);

        TextView newFile = makePillButton("NEW FILE", true, v -> {
            if (guardBusy()) return;
            showNewFileDialog();
        });
        LinearLayout.LayoutParams newParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        newParams.setMarginStart(dp(8));
        pathRow.addView(newFile, newParams);
        page.addView(pathRow);

        TextView hint = new TextView(this);
        hint.setText("Tap a file to open it in the built-in editor. .git internals are hidden.");
        hint.setTextColor(COLOR_MUTED);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        hint.setPadding(0, dp(8), 0, dp(10));
        page.addView(hint);

        File[] children = currentDir.listFiles();
        if (children == null) {
            page.addView(makeEmptyCard(R.drawable.ic_gh_alert, COLOR_WARNING,
                    "Folder cannot be read", "Check storage access or permissions for this path."));
            scroll.addView(page, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scroll;
        }
        List<File> entries = new ArrayList<>();
        for (File child : children) {
            if (child.getName().equals(".git")) continue;
            entries.add(child);
        }
        entries.sort(Comparator
                .comparing((File f) -> f.isDirectory() ? 0 : 1)
                .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));

        if (entries.isEmpty()) {
            page.addView(makeEmptyCard(R.drawable.ic_gh_file, COLOR_MUTED,
                    "This folder is empty",
                    "Use New file to create a file here, then edit and commit it."));
            scroll.addView(page, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scroll;
        }

        Set<String> changedPaths = new HashSet<>();
        for (GitService.StatusItem item : statusItems) changedPaths.add(item.path);
        int shown = Math.min(entries.size(), 600);
        for (int i = 0; i < shown; i++) {
            final File entry = entries.get(i);
            page.addView(makeFileRow(entry, changedPaths));
        }
        if (entries.size() > shown) {
            TextView note = new TextView(this);
            note.setText("Showing first " + shown + " of " + entries.size() + " entries in this folder.");
            note.setTextColor(COLOR_MUTED);
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
            note.setPadding(0, dp(8), 0, 0);
            page.addView(note);
        }

        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View makeFileRow(final File entry, Set<String> changedPaths) {
        boolean directory = entry.isDirectory();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(10), dp(10));
        row.setBackground(rounded(COLOR_SURFACE, dp(11), COLOR_BORDER, dp(1)));
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = new ImageView(this);
        if (directory) {
            icon.setImageResource(R.drawable.ic_gh_repo);
            icon.setColorFilter(COLOR_ACCENT);
        } else {
            icon.setImageResource(R.drawable.ic_gh_file);
            icon.setColorFilter(COLOR_MUTED);
        }
        row.addView(icon, new LinearLayout.LayoutParams(dp(21), dp(21)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(dp(11));
        row.addView(texts, tp);

        TextView name = new TextView(this);
        name.setText(entry.getName());
        name.setTextColor(COLOR_TEXT);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);

        String rel = relativeInsideRepo(entry);
        boolean changed = rel != null && changedPaths.contains(rel);
        TextView sub = new TextView(this);
        String detail;
        if (directory) {
            detail = "Folder";
        } else {
            long length = entry.length();
            detail = formatSize(length);
        }
        if (changed) detail += "  •  changed";
        sub.setText(detail);
        sub.setTextColor(changed ? COLOR_WARNING : COLOR_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        sub.setSingleLine(true);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(2);
        texts.addView(sub, sp);

        if (directory) {
            ImageView chevron = new ImageView(this);
            chevron.setImageResource(R.drawable.ic_gh_chevron);
            chevron.setColorFilter(COLOR_MUTED);
            row.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> {
            if (guardBusy()) return;
            if (directory) {
                browseDir = entry;
                renderContent();
            } else {
                openEditor(entry);
            }
        });
        return row;
    }

    private void showNewFileDialog() {
        if (guardBusy() || repoRoot == null || browseDir == null) return;
        final File parentDir = browseDir;
        final EditText input = makeInput("", "filename.ext", true);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("New file in " + displayRelativePath(parentDir))
                .setView(wrapDialogView(input))
                .setPositiveButton("Create", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(this, "Enter a file name", Toast.LENGTH_SHORT).show();
                return;
            }
            if (name.equals(".") || name.equals("..") || name.startsWith("-")
                    || name.contains("/") || name.contains("\\") || name.contains("\n")
                    || name.contains("\r") || name.contains("\u0000")) {
                Toast.makeText(this, "Enter a simple file name without /", Toast.LENGTH_LONG).show();
                return;
            }
            File target = new File(parentDir, name);
            if (!parentDir.equals(target.getParentFile())) {
                Toast.makeText(this, "Invalid file name", Toast.LENGTH_SHORT).show();
                return;
            }
            if (target.exists()) {
                Toast.makeText(this, "A file or folder with that name already exists", Toast.LENGTH_LONG).show();
                return;
            }
            if (!parentDir.isDirectory() || !parentDir.canWrite()) {
                Toast.makeText(this, "Folder is not writable", Toast.LENGTH_LONG).show();
                return;
            }
            try (FileOutputStream out = new FileOutputStream(target)) {
                // Create an empty file; the editor will open immediately.
            } catch (IOException e) {
                Toast.makeText(this, "Could not create file: " + e.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            openEditor(target);
        });
        focusDialogInput(dialog, input);
    }

    private String displayRelativePath(File dir) {
        String rel = relativeInsideRepo(dir);
        if (rel == null || rel.isEmpty()) return "/";
        return "/" + rel;
    }

    private String relativeInsideRepo(File file) {
        if (repoRoot == null || file == null) return null;
        try {
            String rootPath = new File(repoRoot).getCanonicalPath();
            String path = file.getCanonicalPath();
            if (path.equals(rootPath)) return "";
            if (path.startsWith(rootPath + File.separator)) {
                return path.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.1f GB", mb / 1024.0);
    }

    // ------------------------------------------------------------ shared widgets / dialogs

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(rounded(COLOR_SURFACE, dp(13), COLOR_BORDER, dp(1)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        card.setLayoutParams(lp);
        return card;
    }

    private View makeEmptyCard(int iconRes, int iconColor, String title, String message) {
        LinearLayout card = makeCard();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(18), dp(26), dp(18), dp(26));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconColor);
        card.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(COLOR_TEXT);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16f));
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(10);
        card.addView(titleView, tp);

        TextView bodyView = new TextView(this);
        bodyView.setText(message);
        bodyView.setTextColor(COLOR_MUTED);
        bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        bodyView.setGravity(Gravity.CENTER);
        bodyView.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(5);
        card.addView(bodyView, bp);
        return card;
    }

    private TextView makeDialogLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(COLOR_MUTED);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.08f);
        label.setPadding(dp(2), 0, dp(2), dp(5));
        return label;
    }

    private EditText makeInput(String initial, String hint, boolean singleLine) {
        EditText input = new EditText(this);
        input.setText(initial == null ? "" : initial);
        if (initial != null && !initial.isEmpty()) input.setSelection(input.getText().length());
        input.setHint(hint == null ? "" : hint);
        input.setHintTextColor(COLOR_MUTED);
        input.setTextColor(COLOR_TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15f));
        input.setTypeface(Typeface.MONOSPACE);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (singleLine ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        if (singleLine) input.setSingleLine(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            input.setBackgroundTintList(ColorStateList.valueOf(COLOR_ACCENT));
        }
        return input;
    }

    private View wrapDialogView(View view) {
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(dp(22), dp(8), dp(22), 0);
        frame.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return frame;
    }

    private void focusDialogInput(AlertDialog dialog, EditText input) {
        input.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    private void showError(String title, String message) {
        showTextDialog(title, message == null || message.trim().isEmpty() ? "Unknown error." : message, true);
    }

    private void showInfo(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void showTextDialog(String title, String text, boolean copyable) {
        String body = text == null ? "" : text;
        if (body.length() > 12000) {
            body = body.substring(0, 12000) + "\n\n… truncated …";
        }
        TextView textView = new TextView(this);
        textView.setText(body);
        textView.setTextColor(COLOR_TEXT);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        textView.setTypeface(Typeface.MONOSPACE);
        textView.setLineSpacing(0f, 1.14f);
        textView.setTextIsSelectable(true);
        textView.setPadding(dp(18), dp(10), dp(18), dp(10));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(textView, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(scroll)
                .setPositiveButton("Close", null);
        if (copyable && !body.trim().isEmpty()) {
            final String copy = body;
            builder.setNeutralButton("Copy", (d, w) -> copyText("Copied to clipboard", copy));
        }
        builder.show();
    }

    private void copyText(String toast, String text) {
        if (text == null) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("GitHub", text));
            if (toast != null) Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
        }
    }

    private void openUrl(String url) {
        if (url == null || url.trim().isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No browser available to open link", Toast.LENGTH_LONG).show();
        }
    }

    private void openInTermux() {
        String workDir = repoRoot == null ? TermuxShell.TERMUX_HOME : repoRoot;
        Intent intent = new Intent(ACTION_RUN_COMMAND);
        intent.setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE);
        intent.putExtra(EXTRA_RUN_COMMAND_PATH, TermuxShell.BASH);
        intent.putExtra(EXTRA_RUN_COMMAND_ARGUMENTS, new String[]{"-i"});
        intent.putExtra(EXTRA_RUN_COMMAND_WORKDIR, workDir);
        intent.putExtra(EXTRA_RUN_COMMAND_BACKGROUND, false);
        intent.putExtra(EXTRA_RUN_COMMAND_SESSION_ACTION, "0");
        intent.putExtra(EXTRA_RUN_COMMAND_SHELL_NAME, "github");
        intent.putExtra(EXTRA_RUN_COMMAND_SHELL_CREATE_MODE, "always");
        try {
            startService(intent);
            Toast.makeText(this, "Opening repository in Termux…", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            launchTermuxApp();
        }
    }

    private void openTermuxAuth() {
        Intent intent = new Intent(ACTION_RUN_COMMAND);
        intent.setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE);
        intent.putExtra(EXTRA_RUN_COMMAND_PATH, TermuxShell.BASH);
        intent.putExtra(EXTRA_RUN_COMMAND_ARGUMENTS, new String[]{
                "-c", "\"" + TermuxShell.GH + "\" auth login; exec \"" + TermuxShell.BASH + "\" -i"
        });
        intent.putExtra(EXTRA_RUN_COMMAND_WORKDIR, TermuxShell.TERMUX_HOME);
        intent.putExtra(EXTRA_RUN_COMMAND_BACKGROUND, false);
        intent.putExtra(EXTRA_RUN_COMMAND_SESSION_ACTION, "0");
        intent.putExtra(EXTRA_RUN_COMMAND_SHELL_NAME, "github-auth");
        intent.putExtra(EXTRA_RUN_COMMAND_SHELL_CREATE_MODE, "always");
        try {
            startService(intent);
            Toast.makeText(this, "Starting gh auth login in Termux…", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            launchTermuxApp();
            Toast.makeText(this, "Run: gh auth login", Toast.LENGTH_LONG).show();
        }
    }

    private void launchTermuxApp() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(TERMUX_PACKAGE);
            if (launch != null) {
                startActivity(launch);
            } else {
                Toast.makeText(this, "Termux is not installed", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Unable to open Termux: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
