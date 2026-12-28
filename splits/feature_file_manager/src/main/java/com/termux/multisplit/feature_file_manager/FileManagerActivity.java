package com.termux.multisplit.feature_file_manager;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * feature_file_manager: a file manager for Termux files and folders.
 * Runs under the shared Termux UID, so $HOME and $PREFIX are directly
 * readable/writable, and can also browse shared storage (with All files
 * access) and the filesystem root where permissions allow.
 */
public final class FileManagerActivity extends Activity {
    static final String EXTRA_PATH = "path";

    private static final String PREFS = "file_manager_prefs";
    private static final String KEY_LAST_PATH = "last_path";
    private static final String KEY_SORT_MODE = "sort_mode";
    private static final String KEY_SORT_ASC = "sort_asc";
    private static final String KEY_SHOW_HIDDEN = "show_hidden";
    private static final String KEY_BOOKMARKS = "bookmarks";

    private static final int REQ_STORAGE = 4201;

    private static final int COLOR_BG = 0xFF000000;
    private static final int COLOR_SURFACE = 0xFF121212;
    private static final int COLOR_SURFACE_2 = 0xFF1A1A1A;
    private static final int COLOR_TEXT = 0xFFF5F5F7;
    private static final int COLOR_MUTED = 0xFF9CA3AF;
    private static final int COLOR_ACCENT = 0xFF38BDF8;
    private static final int COLOR_ACCENT_DARK = 0xFF0EA5E9;
    private static final int COLOR_DANGER = 0xFFF87171;
    private static final int COLOR_DIVIDER = 0xFF1F1F1F;
    private static final int COLOR_SELECTED = 0xFF0C3A52;
    private static final int COLOR_CLIPBOARD_BG = 0xFF0B2230;

    private static final int MENU_NEW_FOLDER = 100;
    private static final int MENU_NEW_FILE = 101;
    private static final int MENU_SORT = 102;
    private static final int MENU_HIDDEN = 103;
    private static final int MENU_PASTE = 104;
    private static final int MENU_SELECT_ALL = 105;
    private static final int MENU_SEARCH = 106;
    private static final int MENU_GO_TO = 107;
    private static final int MENU_ADD_BOOKMARK = 108;
    private static final int MENU_REMOVE_BOOKMARK = 109;
    private static final int MENU_REFRESH = 110;
    private static final int MENU_OPEN_TERMUX = 111;

    private static final int CTX_SHARE = 200;
    private static final int CTX_ZIP = 201;
    private static final int CTX_EXTRACT = 202;
    private static final int CTX_OPEN_WITH = 203;
    private static final int CTX_RENAME = 204;
    private static final int CTX_PROPERTIES = 205;
    private static final int CTX_SELECT_ALL = 206;
    private static final int CTX_OPEN_TERMUX = 207;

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

    private interface OperationBody {
        void run(FileUtils.ProgressListener listener, AtomicBoolean cancel) throws Exception;
    }

    private interface OperationCallback {
        void onComplete(boolean cancelled, String error);
    }

    private interface TextCallback {
        void onText(String value);
    }

    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private ProgressDialog progressDialog;
    private boolean operationRunning = false;

    // Views
    private FrameLayout root;
    private LinearLayout content;
    private LinearLayout normalToolbar;
    private LinearLayout selectionToolbar;
    private TextView normalTitle;
    private TextView selectionCount;
    private ImageButton menuButton;
    private ImageButton termuxButton;
    private ImageButton searchButton;
    private ImageButton exitButton;
    private ImageButton moreButton;
    private ImageButton selectionCloseButton;
    private ImageButton selectionTermuxButton;
    private ImageButton selectionCopyButton;
    private ImageButton selectionMoveButton;
    private ImageButton selectionDeleteButton;
    private ImageButton selectionMoreButton;
    private ImageButton upButton;
    private HorizontalScrollView crumbScroll;
    private LinearLayout crumbs;
    private TextView infoText;
    private TextView emptyText;
    private ListView listView;
    private LinearLayout clipboardBar;
    private TextView clipboardText;
    private TextView clipboardPasteButton;
    private TextView clipboardClearButton;
    private View drawerScrim;
    private LinearLayout drawerPanel;
    private LinearLayout bookmarksContainer;
    private TextView drawerStorage;
    private TextView addBookmarkButton;
    private FileAdapter adapter;

    // State
    private File currentDir;
    private boolean searchMode = false;
    private String searchQuery;
    private List<File> searchResults = new ArrayList<>();
    private List<File> displayed = new ArrayList<>();
    private final LinkedHashSet<File> selected = new LinkedHashSet<>();
    private final List<File> clipboard = new ArrayList<>();
    private boolean clipboardCut = false;
    private int sortMode = FileUtils.SORT_NAME;
    private boolean sortAsc = true;
    private boolean showHidden = false;
    private String listingError;
    private int hiddenCountInDir = 0;
    private String pendingPermissionPath;
    private boolean drawerOpen = false;
    private boolean firstResume = true;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        sortMode = prefs.getInt(KEY_SORT_MODE, FileUtils.SORT_NAME);
        sortAsc = prefs.getBoolean(KEY_SORT_ASC, true);
        showHidden = prefs.getBoolean(KEY_SHOW_HIDDEN, false);

        setContentView(buildRoot());
        adapter = new FileAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= displayed.size()) return;
            File file = displayed.get(position);
            if (!selected.isEmpty()) {
                toggleSelection(file);
            } else {
                openItem(file);
            }
        });
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= displayed.size()) return false;
            toggleSelection(displayed.get(position));
            return true;
        });

        String initialPath = null;
        if (savedInstanceState != null) {
            initialPath = savedInstanceState.getString("current_dir");
        }
        if (initialPath == null) {
            initialPath = getIntent().getStringExtra(EXTRA_PATH);
        }
        if (initialPath == null) {
            initialPath = prefs.getString(KEY_LAST_PATH, null);
        }
        File start = null;
        if (initialPath != null && !initialPath.isEmpty()) {
            File candidate = new File(initialPath);
            if (candidate.exists() && candidate.isDirectory()) {
                start = candidate;
            }
        }
        if (start == null) {
            File home = new File(FileUtils.TERMUX_HOME);
            if (home.isDirectory()) {
                start = home;
            } else {
                start = Environment.getExternalStorageDirectory();
            }
        }
        if (isExternalPath(start.getAbsolutePath()) && !hasStorageAccess()) {
            File fallback = new File(FileUtils.TERMUX_HOME);
            if (!fallback.isDirectory()) {
                fallback = new File("/");
            }
            currentDir = fallback;
            refresh();
            requestStorageAccess(start);
        } else {
            navigateTo(start, true);
        }
    }

    // ------------------------------------------------------------------- layout

    private View buildRoot() {
        root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(COLOR_BG);
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        normalToolbar = buildNormalToolbar();
        content.addView(normalToolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));

        selectionToolbar = buildSelectionToolbar();
        selectionToolbar.setVisibility(View.GONE);
        content.addView(selectionToolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));

        // Path row with Up button and tappable breadcrumbs.
        LinearLayout pathRow = new LinearLayout(this);
        pathRow.setOrientation(LinearLayout.HORIZONTAL);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);
        pathRow.setBackgroundColor(0xFF0B0B0B);
        pathRow.setPadding(dp(2), 0, dp(6), 0);

        upButton = makeImageButton(R.drawable.ic_file_up, "Up", v -> goUp());
        pathRow.addView(upButton, new LinearLayout.LayoutParams(dp(42), dp(42)));

        crumbScroll = new HorizontalScrollView(this);
        crumbScroll.setHorizontalScrollBarEnabled(false);
        crumbScroll.setFillViewport(false);
        crumbs = new LinearLayout(this);
        crumbs.setOrientation(LinearLayout.HORIZONTAL);
        crumbs.setGravity(Gravity.CENTER_VERTICAL);
        crumbScroll.addView(crumbs, new HorizontalScrollView.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        pathRow.addView(crumbScroll, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        content.addView(pathRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addDivider(content);

        infoText = new TextView(this);
        infoText.setTextColor(COLOR_MUTED);
        infoText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        infoText.setPadding(dp(14), dp(6), dp(14), dp(6));
        infoText.setSingleLine(true);
        infoText.setEllipsize(TextUtils.TruncateAt.END);
        infoText.setBackgroundColor(COLOR_BG);
        content.addView(infoText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        clipboardBar = buildClipboardBar();
        clipboardBar.setVisibility(View.GONE);
        content.addView(clipboardBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addDivider(content);

        FrameLayout listHost = new FrameLayout(this);
        listView = new ListView(this);
        listView.setBackgroundColor(COLOR_BG);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setVerticalScrollBarEnabled(true);
        listView.setScrollbarFadingEnabled(false);
        listView.setPadding(0, dp(2), 0, dp(16));
        listView.setClipToPadding(false);
        listHost.addView(listView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyText = new TextView(this);
        emptyText.setTextColor(COLOR_MUTED);
        emptyText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setLineSpacing(0f, 1.2f);
        emptyText.setPadding(dp(28), dp(28), dp(28), dp(28));
        emptyText.setVisibility(View.GONE);
        listHost.addView(emptyText, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        listView.setEmptyView(emptyText);
        content.addView(listHost, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Slide-out navigation drawer.
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(0x99000000);
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setOnClickListener(v -> closeDrawer());
        root.addView(drawerScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        drawerPanel = buildDrawerPanel();
        drawerPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(
                dp(300), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START);
        root.addView(drawerPanel, drawerLp);
        return root;
    }

    private LinearLayout buildNormalToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(COLOR_BG);
        bar.setPadding(dp(4), 0, dp(4), 0);

        menuButton = makeImageButton(R.drawable.ic_file_menu, "Menu", v -> openDrawer());
        bar.addView(menuButton, new LinearLayout.LayoutParams(dp(46), dp(46)));

        normalTitle = new TextView(this);
        normalTitle.setText("File Manager");
        normalTitle.setTextColor(COLOR_TEXT);
        normalTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        normalTitle.setTypeface(Typeface.DEFAULT_BOLD);
        normalTitle.setSingleLine(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMarginStart(dp(6));
        bar.addView(normalTitle, titleLp);

        termuxButton = makeImageButton(R.drawable.ic_file_terminal,
                "Open current folder in Termux", v -> openCurrentInTermux());
        bar.addView(termuxButton, new LinearLayout.LayoutParams(dp(44), dp(44)));

        searchButton = makeImageButton(R.drawable.ic_file_search, "Search",
                v -> showSearchDialog());
        bar.addView(searchButton, new LinearLayout.LayoutParams(dp(44), dp(44)));

        moreButton = makeImageButton(R.drawable.ic_file_more, "More options",
                v -> showNormalMenu(v));
        bar.addView(moreButton, new LinearLayout.LayoutParams(dp(44), dp(44)));

        exitButton = makeImageButton(R.drawable.ic_file_exit, "Exit file manager",
                v -> exitFileManager());
        bar.addView(exitButton, new LinearLayout.LayoutParams(dp(44), dp(44)));
        return bar;
    }

    private LinearLayout buildSelectionToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF0C2434);
        bar.setPadding(dp(4), 0, dp(4), 0);

        selectionCloseButton = makeImageButton(R.drawable.ic_file_close, "Clear selection",
                v -> clearSelection());
        bar.addView(selectionCloseButton, new LinearLayout.LayoutParams(dp(44), dp(44)));

        selectionCount = new TextView(this);
        selectionCount.setTextColor(COLOR_TEXT);
        selectionCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        selectionCount.setTypeface(Typeface.DEFAULT_BOLD);
        selectionCount.setSingleLine(true);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        countLp.setMarginStart(dp(4));
        bar.addView(selectionCount, countLp);

        selectionCopyButton = makeImageButton(R.drawable.ic_file_copy, "Copy",
                v -> copySelected(false));
        bar.addView(selectionCopyButton, new LinearLayout.LayoutParams(dp(42), dp(42)));

        selectionMoveButton = makeImageButton(R.drawable.ic_file_move, "Move",
                v -> copySelected(true));
        bar.addView(selectionMoveButton, new LinearLayout.LayoutParams(dp(42), dp(42)));

        selectionDeleteButton = makeImageButton(R.drawable.ic_file_delete, "Delete",
                v -> confirmDelete(new ArrayList<>(selected)));
        selectionDeleteButton.setColorFilter(COLOR_DANGER);
        bar.addView(selectionDeleteButton, new LinearLayout.LayoutParams(dp(42), dp(42)));

        selectionTermuxButton = makeImageButton(R.drawable.ic_file_terminal,
                "Open in Termux", v -> openSelectionInTermux());
        bar.addView(selectionTermuxButton, new LinearLayout.LayoutParams(dp(42), dp(42)));

        selectionMoreButton = makeImageButton(R.drawable.ic_file_more, "Selection actions",
                v -> showSelectionMenu(v));
        bar.addView(selectionMoreButton, new LinearLayout.LayoutParams(dp(42), dp(42)));
        return bar;
    }

    private LinearLayout buildClipboardBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(COLOR_CLIPBOARD_BG);
        bar.setPadding(dp(14), dp(2), dp(4), dp(2));

        clipboardText = new TextView(this);
        clipboardText.setTextColor(0xFFBAE6FD);
        clipboardText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        clipboardText.setSingleLine(true);
        clipboardText.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(clipboardText, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        clipboardPasteButton = makeTextButton("PASTE", COLOR_ACCENT, 12f, v -> pasteClipboard());
        bar.addView(clipboardPasteButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));

        clipboardClearButton = makeTextButton("CLEAR", COLOR_MUTED, 11f, v -> {
            clipboard.clear();
            clipboardCut = false;
            updateClipboardBar();
            if (adapter != null) adapter.notifyDataSetChanged();
        });
        bar.addView(clipboardClearButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
        return bar;
    }

    private View divider() {
        View view = new View(this);
        view.setBackgroundColor(COLOR_DIVIDER);
        return view;
    }

    private void addDivider(LinearLayout parent) {
        parent.addView(divider(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
    }

    private ImageButton makeImageButton(int iconRes, String description, View.OnClickListener listener) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(iconRes);
        button.setColorFilter(COLOR_TEXT);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setPadding(dp(11), dp(11), dp(11), dp(11));
        button.setContentDescription(description);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF), new ColorDrawable(Color.TRANSPARENT), null));
        button.setOnClickListener(listener);
        return button;
    }

    private TextView makeTextButton(String label, int color, float sizeSp, View.OnClickListener listener) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(color);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setLetterSpacing(0.06f);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(10), dp(8), dp(10), dp(8));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        if (tv.resourceId != 0) {
            button.setBackgroundResource(tv.resourceId);
        } else {
            button.setBackgroundColor(Color.TRANSPARENT);
        }
        button.setOnClickListener(listener);
        return button;
    }

    private GradientDrawable roundedBackground(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    // ------------------------------------------------------------------ drawer

    private LinearLayout buildDrawerPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF101014);
        panel.setClickable(true);
        panel.setElevation(dp(12));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(8), 0, dp(24));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(18), dp(16), dp(10));
        TextView drawerTitle = new TextView(this);
        drawerTitle.setText("File Manager");
        drawerTitle.setTextColor(COLOR_TEXT);
        drawerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        drawerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(drawerTitle);
        TextView drawerSubtitle = new TextView(this);
        drawerSubtitle.setText("Termux shared storage");
        drawerSubtitle.setTextColor(COLOR_MUTED);
        drawerSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        header.addView(drawerSubtitle, subLp);
        body.addView(header);

        addSectionLabel(body, "LOCATIONS");
        String[][] locations = {
                {"Termux home", FileUtils.TERMUX_HOME, "~ / scripts, projects, configs", String.valueOf(0xFF0EA5E9)},
                {"Termux prefix", FileUtils.TERMUX_PREFIX, "usr/ binaries, libs, share", String.valueOf(0xFF6366F1)},
                {"Internal storage", FileUtils.EXTERNAL_STORAGE, "Shared device storage", String.valueOf(0xFF059669)},
                {"Downloads", FileUtils.EXTERNAL_STORAGE + "/Download", "Downloaded files", String.valueOf(0xFFD97706)},
                {"Root", "/", "Filesystem root", String.valueOf(0xFF475569)}
        };
        int[] locationIcons = {
                R.drawable.ic_file_home,
                R.drawable.ic_file_terminal,
                R.drawable.ic_file_storage,
                R.drawable.ic_file_download,
                R.drawable.ic_file_root
        };
        for (int locationIndex = 0; locationIndex < locations.length; locationIndex++) {
            String[] location = locations[locationIndex];
            final String path = location[1];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(9), dp(16), dp(9));
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            if (tv.resourceId != 0) {
                row.setBackgroundResource(tv.resourceId);
            }
            ImageView badge = new ImageView(this);
            badge.setImageResource(locationIcons[locationIndex]);
            badge.setColorFilter(Color.WHITE);
            badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
            badge.setPadding(dp(8), dp(8), dp(8), dp(8));
            badge.setBackground(roundedBackground(Integer.parseInt(location[3]), 8));
            row.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            colLp.setMarginStart(dp(12));
            TextView label = new TextView(this);
            label.setText(location[0]);
            label.setTextColor(COLOR_TEXT);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            textCol.addView(label);
            TextView sub = new TextView(this);
            sub.setText(location[2]);
            sub.setTextColor(COLOR_MUTED);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(sub);
            row.addView(textCol, colLp);
            row.setOnClickListener(v -> navigateTo(new File(path)));
            body.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout bookmarkHeader = new LinearLayout(this);
        bookmarkHeader.setOrientation(LinearLayout.HORIZONTAL);
        bookmarkHeader.setGravity(Gravity.CENTER_VERTICAL);
        bookmarkHeader.setPadding(dp(20), dp(16), dp(8), dp(2));
        TextView bookmarkLabel = new TextView(this);
        bookmarkLabel.setText("BOOKMARKS");
        bookmarkLabel.setTextColor(COLOR_MUTED);
        bookmarkLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        bookmarkLabel.setTypeface(Typeface.DEFAULT_BOLD);
        bookmarkLabel.setLetterSpacing(0.12f);
        bookmarkHeader.addView(bookmarkLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        addBookmarkButton = makeTextButton("+ ADD CURRENT", COLOR_ACCENT, 11f,
                v -> addCurrentBookmark());
        bookmarkHeader.addView(addBookmarkButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        body.addView(bookmarkHeader);

        bookmarksContainer = new LinearLayout(this);
        bookmarksContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(bookmarksContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        drawerStorage = new TextView(this);
        drawerStorage.setTextColor(COLOR_MUTED);
        drawerStorage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        drawerStorage.setPadding(dp(20), dp(16), dp(20), dp(8));
        body.addView(drawerStorage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        scroll.addView(body, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        return panel;
    }

    private void addSectionLabel(LinearLayout parent, String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(COLOR_MUTED);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.12f);
        label.setPadding(dp(20), dp(12), dp(16), dp(4));
        parent.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void openDrawer() {
        if (drawerOpen || drawerPanel == null) return;
        refreshDrawer();
        drawerOpen = true;
        drawerScrim.setVisibility(View.VISIBLE);
        drawerScrim.setAlpha(0f);
        drawerScrim.animate().alpha(1f).setDuration(180).start();
        drawerPanel.setVisibility(View.VISIBLE);
        drawerPanel.setTranslationX(-dp(300));
        drawerPanel.animate().translationX(0f).setDuration(200).start();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        drawerPanel.animate().translationX(-dp(300)).setDuration(160)
                .withEndAction(() -> drawerPanel.setVisibility(View.GONE)).start();
        drawerScrim.animate().alpha(0f).setDuration(160)
                .withEndAction(() -> drawerScrim.setVisibility(View.GONE)).start();
    }

    private void refreshDrawer() {
        if (bookmarksContainer == null) return;
        bookmarksContainer.removeAllViews();
        List<String> bookmarks = loadBookmarks();
        if (bookmarks.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No bookmarks yet. Open a folder and tap + ADD CURRENT.");
            empty.setTextColor(COLOR_MUTED);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            empty.setLineSpacing(0f, 1.15f);
            empty.setPadding(dp(20), dp(8), dp(20), dp(8));
            bookmarksContainer.addView(empty, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        } else {
            for (String path : bookmarks) {
                final String bookmarkPath = path;
                File file = new File(path);
                String name = file.getName();
                if (name.isEmpty()) name = path;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(8), dp(16), dp(8));
                TypedValue tv = new TypedValue();
                getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
                if (tv.resourceId != 0) row.setBackgroundResource(tv.resourceId);
                ImageView badge = new ImageView(this);
                badge.setImageResource(R.drawable.ic_file_star);
                badge.setColorFilter(Color.WHITE);
                badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
                badge.setPadding(dp(8), dp(8), dp(8), dp(8));
                badge.setBackground(roundedBackground(0xFF0369A1, 8));
                row.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));
                LinearLayout textCol = new LinearLayout(this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                colLp.setMarginStart(dp(12));
                TextView label = new TextView(this);
                label.setText(name);
                label.setTextColor(COLOR_TEXT);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                textCol.addView(label);
                TextView sub = new TextView(this);
                sub.setText(path);
                sub.setTextColor(COLOR_MUTED);
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                sub.setSingleLine(true);
                sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                textCol.addView(sub);
                row.addView(textCol, colLp);
                row.setOnClickListener(v -> navigateTo(new File(bookmarkPath)));
                row.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this)
                            .setTitle("Remove bookmark")
                            .setMessage("Remove \"" + bookmarkPath + "\" from bookmarks?")
                            .setPositiveButton("Remove", (d, w) -> removeBookmark(bookmarkPath))
                            .setNegativeButton("Cancel", null)
                            .show();
                    return true;
                });
                bookmarksContainer.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }
        drawerStorage.setText("Storage: " + FileUtils.storageSummary(
                currentDir != null ? currentDir : new File("/")));
    }

    private List<String> loadBookmarks() {
        List<String> list = new ArrayList<>();
        String raw = prefs.getString(KEY_BOOKMARKS, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                String path = array.optString(i, "");
                if (!path.isEmpty() && !list.contains(path)) list.add(path);
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    private void saveBookmarks(List<String> bookmarks) {
        JSONArray array = new JSONArray();
        for (String path : bookmarks) array.put(path);
        prefs.edit().putString(KEY_BOOKMARKS, array.toString()).apply();
    }

    private void addCurrentBookmark() {
        if (currentDir == null) return;
        String path = currentDir.getAbsolutePath();
        List<String> bookmarks = loadBookmarks();
        if (bookmarks.contains(path)) {
            Toast.makeText(this, "Folder already bookmarked", Toast.LENGTH_SHORT).show();
            return;
        }
        bookmarks.add(path);
        saveBookmarks(bookmarks);
        refreshDrawer();
        Toast.makeText(this, "Bookmarked " + currentDir.getName(), Toast.LENGTH_SHORT).show();
    }

    private void removeBookmark(String path) {
        List<String> bookmarks = loadBookmarks();
        bookmarks.remove(path);
        saveBookmarks(bookmarks);
        refreshDrawer();
        Toast.makeText(this, "Bookmark removed", Toast.LENGTH_SHORT).show();
    }

    private boolean isCurrentBookmarked() {
        return currentDir != null && loadBookmarks().contains(currentDir.getAbsolutePath());
    }

    // ---------------------------------------------------------------- adapter

    private static final class ViewHolder {
        LinearLayout row;
        CheckBox check;
        ImageView badge;
        TextView name;
        TextView meta;
    }

    private final class FileAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return displayed.size();
        }

        @Override
        public File getItem(int position) {
            return displayed.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(FileManagerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(64));
                row.setPadding(dp(8), dp(6), dp(12), dp(6));

                CheckBox check = new CheckBox(FileManagerActivity.this);
                check.setClickable(false);
                check.setFocusable(false);
                check.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
                row.addView(check, new LinearLayout.LayoutParams(dp(36), dp(40)));

                ImageView badge = new ImageView(FileManagerActivity.this);
                badge.setColorFilter(Color.WHITE);
                badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
                badge.setPadding(dp(8), dp(8), dp(8), dp(8));
                row.addView(badge, new LinearLayout.LayoutParams(dp(42), dp(42)));

                LinearLayout textCol = new LinearLayout(FileManagerActivity.this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                colLp.setMarginStart(dp(12));

                TextView name = new TextView(FileManagerActivity.this);
                name.setTextColor(COLOR_TEXT);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                textCol.addView(name);

                TextView meta = new TextView(FileManagerActivity.this);
                meta.setTextColor(COLOR_MUTED);
                meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                meta.setSingleLine(true);
                meta.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                metaLp.topMargin = dp(2);
                textCol.addView(meta, metaLp);
                row.addView(textCol, colLp);

                holder = new ViewHolder();
                holder.row = row;
                holder.check = check;
                holder.badge = badge;
                holder.name = name;
                holder.meta = meta;
                row.setTag(holder);
                convertView = row;
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            File file = displayed.get(position);
            boolean isSelected = selected.contains(file);
            boolean isCut = clipboardCut && clipboard.contains(file);
            boolean selectionMode = !selected.isEmpty();

            holder.check.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            holder.check.setChecked(isSelected);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(isSelected ? COLOR_SELECTED : Color.TRANSPARENT);
            holder.row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), bg, null));
            holder.row.setAlpha(isCut ? 0.55f : 1f);

            applyBadge(holder.badge, file);
            holder.name.setText(file.getName());

            boolean link = FileUtils.isSymlink(file);
            boolean dir = file.isDirectory();
            if (link) {
                String target = FileUtils.readLink(file);
                holder.meta.setText("Link → " + (target == null ? "?" : target)
                        + "  •  " + FileUtils.formatDate(file.lastModified()));
            } else if (dir) {
                holder.meta.setText("Folder  •  " + FileUtils.formatDate(file.lastModified()));
            } else {
                holder.meta.setText(FileUtils.formatSize(file.length())
                        + "  •  " + FileUtils.formatDate(file.lastModified()));
            }
            return convertView;
        }
    }

    private void applyBadge(ImageView badge, File file) {
        int iconRes;
        int color;
        String description;
        if (FileUtils.isSymlink(file)) {
            iconRes = R.drawable.ic_file_link;
            color = 0xFF8B5CF6;
            description = "Symbolic link";
        } else if (file.isDirectory()) {
            iconRes = R.drawable.ic_file_folder;
            color = 0xFF0EA5E9;
            description = "Folder";
        } else {
            String name = file.getName();
            int dot = name.lastIndexOf('.');
            String ext = (dot > 0 && dot < name.length() - 1)
                    ? name.substring(dot + 1).toLowerCase(Locale.US) : "";
            if (ext.equals("apk") || ext.equals("aab") || ext.equals("xapk") || ext.equals("apks")) {
                iconRes = R.drawable.ic_file_apk;
                color = 0xFF15803D;
                description = "Android package";
            } else if (isOneOf(ext, "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif",
                    "svg", "tiff", "ico")) {
                iconRes = R.drawable.ic_file_image;
                color = 0xFF059669;
                description = "Image";
            } else if (ext.equals("zip") || ext.equals("tar") || ext.equals("gz")
                    || ext.equals("tgz") || ext.equals("bz2") || ext.equals("tbz2")
                    || ext.equals("xz") || ext.equals("txz") || ext.equals("7z")
                    || ext.equals("rar") || ext.equals("zst")) {
                iconRes = R.drawable.ic_file_archive;
                color = 0xFFD97706;
                description = "Archive";
            } else if (isOneOf(ext, "mp3", "wav", "ogg", "opus", "flac", "m4a", "aac", "amr")) {
                iconRes = R.drawable.ic_file_audio;
                color = 0xFFDB2777;
                description = "Audio";
            } else if (isOneOf(ext, "mp4", "mkv", "webm", "avi", "mov", "3gp", "flv", "m4v")) {
                iconRes = R.drawable.ic_file_video;
                color = 0xFFDC2626;
                description = "Video";
            } else if (ext.equals("pdf")) {
                iconRes = R.drawable.ic_file_pdf;
                color = 0xFFB91C1C;
                description = "PDF document";
            } else if (isOneOf(ext, "sh", "bash", "zsh", "py", "java", "kt", "kts", "js",
                    "mjs", "cjs", "ts", "tsx", "jsx", "c", "h", "cpp", "cc", "hpp", "rs",
                    "go", "rb", "php", "lua", "pl", "swift", "cs", "sql", "vue", "svelte",
                    "json", "xml", "yaml", "yml", "toml", "gradle", "properties", "ini",
                    "conf", "cfg", "html", "htm", "css")) {
                iconRes = R.drawable.ic_file_code;
                color = 0xFF6366F1;
                description = "Code file";
            } else if (FileUtils.isTextFile(file) || isOneOf(ext, "txt", "md", "log", "csv",
                    "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp")) {
                iconRes = R.drawable.ic_file_text;
                color = 0xFF4F46E5;
                description = "Text document";
            } else {
                iconRes = R.drawable.ic_file_file;
                color = 0xFF475569;
                description = "File";
            }
        }
        badge.setImageResource(iconRes);
        badge.setBackground(roundedBackground(color, 9));
        badge.setContentDescription(description);
    }

    private boolean isOneOf(String value, String... candidates) {
        for (String candidate : candidates) {
            if (candidate.equals(value)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------- state

    private List<File> buildDisplayed() {
        List<File> source = new ArrayList<>();
        listingError = null;
        hiddenCountInDir = 0;
        if (searchMode) {
            for (File file : searchResults) {
                if (!showHidden && file.getName().startsWith(".")) {
                    hiddenCountInDir++;
                    continue;
                }
                source.add(file);
            }
        } else if (currentDir != null) {
            File[] children = currentDir.listFiles();
            if (children == null) {
                listingError = "Cannot read this folder\n" + currentDir.getAbsolutePath();
            } else {
                for (File child : children) {
                    if (!showHidden && child.getName().startsWith(".")) {
                        hiddenCountInDir++;
                        continue;
                    }
                    source.add(child);
                }
            }
        }
        Collections.sort(source, FileUtils.comparator(sortMode, sortAsc));
        return source;
    }

    private void refresh() {
        if (currentDir == null) return;
        displayed = buildDisplayed();
        if (!selected.isEmpty()) {
            selected.retainAll(new HashSet<>(displayed));
        }
        updateEmptyText();
        updateToolbars();
        updateInfo();
        updateBreadcrumbs();
        updateClipboardBar();
        if (adapter != null) adapter.notifyDataSetChanged();
        if (!searchMode) {
            prefs.edit().putString(KEY_LAST_PATH, currentDir.getAbsolutePath()).apply();
        }
    }

    private void updateEmptyText() {
        String message;
        if (searchMode) {
            message = "No matches for \"" + searchQuery + "\"";
        } else if (listingError != null) {
            message = listingError;
        } else if (hiddenCountInDir > 0) {
            message = "No visible files.\n" + hiddenCountInDir + " hidden item"
                    + (hiddenCountInDir == 1 ? "" : "s")
                    + " can be shown from the menu.";
        } else {
            message = "This folder is empty";
        }
        emptyText.setText(message);
    }

    private void updateToolbars() {
        boolean selectionMode = !selected.isEmpty();
        normalToolbar.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        selectionToolbar.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        if (selectionMode) {
            selectionCount.setText(selected.size() + " selected");
            if (selectionTermuxButton != null) {
                selectionTermuxButton.setAlpha(selected.size() == 1 ? 1f : 0.35f);
            }
        }
    }

    private void updateInfo() {
        int count = displayed.size();
        String text;
        if (searchMode) {
            String query = searchQuery == null ? "" : searchQuery;
            text = count + (count == 1 ? " result" : " results") + " for \"" + query + "\""
                    + " in " + currentDir.getAbsolutePath();
            if (count >= 1000) text += " (limit reached)";
        } else {
            String storage = FileUtils.storageSummary(currentDir);
            text = count + (count == 1 ? " item" : " items");
            if (!storage.isEmpty()) text += "  •  " + storage;
            if (count == 0 && hiddenCountInDir > 0) {
                text += "  •  " + hiddenCountInDir + " hidden";
            }
        }
        infoText.setText(text);
    }

    private void updateClipboardBar() {
        if (clipboard.isEmpty()) {
            clipboardBar.setVisibility(View.GONE);
            return;
        }
        clipboardBar.setVisibility(View.VISIBLE);
        clipboardText.setText("Clipboard: " + clipboard.size()
                + (clipboard.size() == 1 ? " item" : " items")
                + (clipboardCut ? "  (cut)" : "  (copy)"));
    }

    private void updateBreadcrumbs() {
        crumbs.removeAllViews();
        if (searchMode) {
            TextView label = new TextView(this);
            label.setText("Search: " + searchQuery);
            label.setTextColor(COLOR_ACCENT);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            label.setPadding(dp(8), dp(8), dp(8), dp(8));
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            crumbs.addView(label);
            return;
        }
        if (currentDir == null) return;
        String path = currentDir.getAbsolutePath();
        addCrumb("/", "/", path.equals("/"));
        StringBuilder accumulated = new StringBuilder();
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) continue;
            accumulated.append('/').append(part);
            String fullPath = accumulated.toString();
            boolean isLast = i == parts.length - 1;
            TextView separator = new TextView(this);
            separator.setText("›");
            separator.setTextColor(0xFF4B5563);
            separator.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            separator.setPadding(0, 0, 0, 0);
            crumbs.addView(separator);
            addCrumb(part, fullPath, isLast);
        }
        crumbScroll.post(() -> crumbScroll.fullScroll(View.FOCUS_RIGHT));
    }

    private void addCrumb(String label, String path, boolean active) {
        TextView crumb = new TextView(this);
        crumb.setText(label);
        crumb.setTextColor(active ? COLOR_TEXT : COLOR_ACCENT);
        crumb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        crumb.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        crumb.setSingleLine(true);
        crumb.setPadding(dp(8), dp(9), dp(8), dp(9));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        if (tv.resourceId != 0) crumb.setBackgroundResource(tv.resourceId);
        if (!active) {
            crumb.setOnClickListener(v -> navigateTo(new File(path)));
        }
        crumbs.addView(crumb);
    }

    // --------------------------------------------------------------- selection

    private void toggleSelection(File file) {
        if (selected.contains(file)) {
            selected.remove(file);
        } else {
            selected.add(file);
        }
        updateToolbars();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void clearSelection() {
        if (selected.isEmpty()) return;
        selected.clear();
        updateToolbars();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void selectAll() {
        if (displayed.isEmpty()) {
            Toast.makeText(this, "Nothing to select", Toast.LENGTH_SHORT).show();
            return;
        }
        selected.clear();
        selected.addAll(displayed);
        updateToolbars();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void copySelected(boolean cut) {
        if (selected.isEmpty()) return;
        clipboard.clear();
        clipboard.addAll(selected);
        clipboardCut = cut;
        selected.clear();
        updateToolbars();
        updateClipboardBar();
        if (adapter != null) adapter.notifyDataSetChanged();
        Toast.makeText(this, (cut ? "Cut " : "Copied ") + clipboard.size()
                + (clipboard.size() == 1 ? " item" : " items"), Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------- navigation

    private void navigateTo(File dir) {
        navigateTo(dir, false);
    }

    private void navigateTo(File dir, boolean initial) {
        if (dir == null) return;
        String path = dir.getAbsolutePath();
        if (isExternalPath(path) && !hasStorageAccess()) {
            requestStorageAccess(dir);
            return;
        }
        if (!dir.exists() || !dir.isDirectory()) {
            if (!initial) {
                Toast.makeText(this, "Folder not found: " + path, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (drawerOpen) closeDrawer();
        searchMode = false;
        searchQuery = null;
        searchResults.clear();
        currentDir = dir;
        selected.clear();
        refresh();
        if (!initial) listView.setSelection(0);
    }

    private void goUp() {
        if (searchMode) {
            exitSearch();
            return;
        }
        if (currentDir == null) return;
        File parent = currentDir.getParentFile();
        if (parent != null && !parent.equals(currentDir)) {
            navigateTo(parent);
        } else {
            Toast.makeText(this, "At root", Toast.LENGTH_SHORT).show();
        }
    }

    private void exitSearch() {
        if (!searchMode) return;
        searchMode = false;
        searchQuery = null;
        searchResults.clear();
        selected.clear();
        refresh();
    }

    private void afterMutation() {
        selected.clear();
        if (searchMode) {
            searchMode = false;
            searchQuery = null;
            searchResults.clear();
        }
        refresh();
    }

    private void openItem(File file) {
        if (file == null) return;
        if (file.isDirectory()) {
            navigateTo(file);
            return;
        }
        if (!file.exists() && !FileUtils.isSymlink(file)) {
            Toast.makeText(this, "File no longer exists", Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }
        if (FileUtils.archiveType(file.getName()) != FileUtils.ARCHIVE_NONE) {
            confirmExtract(file);
            return;
        }
        if (FileUtils.isImageFile(file)) {
            Intent intent = new Intent(this, ImageViewerActivity.class);
            intent.putExtra(ImageViewerActivity.EXTRA_PATH, file.getAbsolutePath());
            startActivity(intent);
            return;
        }
        if (FileUtils.isTextFile(file) && !FileUtils.looksBinary(file)) {
            openInEditor(file);
            return;
        }
        openExternally(file);
    }

    private void openInEditor(File file) {
        if (file.length() > 2 * 1024 * 1024) {
            Toast.makeText(this, "File too large for the editor (max 2 MB)", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, TextEditorActivity.class);
        intent.putExtra(TextEditorActivity.EXTRA_PATH, file.getAbsolutePath());
        startActivity(intent);
    }

    private void openExternally(File file) {
        if (file.isDirectory()) return;
        Uri uri = FileContentProvider.uriFor(file);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, FileUtils.mimeType(file));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri(file.getName(), uri));
        try {
            startActivity(Intent.createChooser(intent, "Open with"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open " + file.getName(), Toast.LENGTH_LONG).show();
        } catch (SecurityException e) {
            Toast.makeText(this, "Cannot open file: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void shareSelected() {
        List<File> files = new ArrayList<>();
        for (File file : selected) {
            if (file.isFile()) files.add(file);
        }
        if (files.isEmpty()) {
            Toast.makeText(this, "Select one or more files to share", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>();
        for (File file : files) uris.add(FileContentProvider.uriFor(file));
        Intent intent;
        if (uris.size() == 1) {
            intent = new Intent(Intent.ACTION_SEND);
            intent.setType(FileUtils.mimeType(files.get(0)));
            intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            String firstMime = FileUtils.mimeType(files.get(0));
            boolean sameMime = true;
            for (File file : files) {
                if (!firstMime.equals(FileUtils.mimeType(file))) {
                    sameMime = false;
                    break;
                }
            }
            intent.setType(sameMime ? firstMime : "*/*");
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        ClipData clip = ClipData.newRawUri("files", uris.get(0));
        for (int i = 1; i < uris.size(); i++) {
            clip.addItem(new ClipData.Item(uris.get(i)));
        }
        intent.setClipData(clip);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent, "Share via"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can share this", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------- operations

    private void pasteClipboard() {
        if (clipboard.isEmpty()) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        if (searchMode) {
            Toast.makeText(this, "Exit search before pasting", Toast.LENGTH_SHORT).show();
            return;
        }
        if (currentDir == null) return;
        final File targetDir = currentDir;
        List<File> validSources = new ArrayList<>();
        boolean conflicts = false;
        for (File src : clipboard) {
            if (!src.exists() && !FileUtils.isSymlink(src)) continue;
            boolean sameParent = false;
            try {
                sameParent = src.getParentFile() != null
                        && src.getParentFile().getCanonicalPath().equals(targetDir.getCanonicalPath());
            } catch (IOException ignored) {
            }
            if (clipboardCut && sameParent) continue;
            if (src.isDirectory() && !FileUtils.isSymlink(src)
                    && FileUtils.isInside(targetDir, src)) {
                Toast.makeText(this, "Cannot paste " + src.getName() + " into itself",
                        Toast.LENGTH_LONG).show();
                continue;
            }
            File dest = new File(targetDir, src.getName());
            if (!clipboardCut && sameParent && dest.equals(src)) {
                // Copy into the same folder duplicates the item; no overwrite prompt.
            } else if (dest.exists() || FileUtils.isSymlink(dest)) {
                if (!(src.equals(dest))) conflicts = true;
            }
            validSources.add(src);
        }
        if (validSources.isEmpty()) {
            Toast.makeText(this, "Nothing to paste", Toast.LENGTH_SHORT).show();
            return;
        }
        if (conflicts) {
            new AlertDialog.Builder(this)
                    .setTitle("Items already exist")
                    .setMessage("Some items already exist in " + targetDir.getName()
                            + ". Replace the existing items or keep both copies?")
                    .setPositiveButton("Keep both", (d, w) -> startPaste(validSources, false, targetDir))
                    .setNeutralButton("Replace", (d, w) -> startPaste(validSources, true, targetDir))
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            startPaste(validSources, false, targetDir);
        }
    }

    private void startPaste(final List<File> sources, final boolean replaceExisting,
                            final File targetDir) {
        final boolean cut = clipboardCut;
        final int total = sources.size();
        runOperation(cut ? "Moving" : "Copying", "Preparing…", (listener, cancel) -> {
            List<String> failures = new ArrayList<>();
            for (File src : sources) {
                FileUtils.checkCancel(cancel);
                File dest = new File(targetDir, src.getName());
                boolean sameParent = false;
                boolean samePath = false;
                try {
                    sameParent = src.getParentFile() != null
                            && src.getParentFile().getCanonicalPath().equals(targetDir.getCanonicalPath());
                    samePath = dest.getCanonicalPath().equals(src.getCanonicalPath());
                } catch (IOException ignored) {
                }
                if (cut && sameParent) continue;
                if (!cut && samePath) {
                    dest = FileUtils.uniqueFile(targetDir, src.getName(), src.isDirectory());
                } else if (dest.exists() || FileUtils.isSymlink(dest)) {
                    if (!replaceExisting) {
                        dest = FileUtils.uniqueFile(targetDir, src.getName(), src.isDirectory());
                    }
                }
                if (src.isDirectory() && !FileUtils.isSymlink(src)
                        && FileUtils.isInside(dest, src)) {
                    failures.add("Cannot paste " + src.getName() + " into itself");
                    continue;
                }
                try {
                    if (cut) {
                        FileUtils.moveRecursive(src, dest, listener, cancel);
                    } else {
                        FileUtils.copyRecursive(src, dest, listener, cancel);
                    }
                } catch (FileUtils.CancelledException e) {
                    throw e;
                } catch (IOException e) {
                    failures.add(src.getName() + ": " + e.getMessage());
                }
            }
            if (!failures.isEmpty()) {
                throw new IOException(failures.size() + " of " + total + " failed: " + failures.get(0));
            }
        }, (cancelled, error) -> {
            if (cancelled) {
                Toast.makeText(this, "Cancelled", Toast.LENGTH_SHORT).show();
            } else if (error != null) {
                Toast.makeText(this, "Paste failed: " + error, Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Pasted " + total + (total == 1 ? " item" : " items"),
                        Toast.LENGTH_SHORT).show();
                if (cut) {
                    clipboard.clear();
                    clipboardCut = false;
                }
            }
            afterMutation();
        });
    }

    private void confirmDelete(final List<File> files) {
        if (files == null || files.isEmpty()) return;
        StringBuilder message = new StringBuilder();
        message.append("Delete ").append(files.size())
                .append(files.size() == 1 ? " item" : " items")
                .append("? This cannot be undone.");
        int shown = Math.min(files.size(), 6);
        for (int i = 0; i < shown; i++) {
            message.append("\n\n• ").append(files.get(i).getName());
        }
        if (files.size() > shown) {
            message.append("\n• …and ").append(files.size() - shown).append(" more");
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete")
                .setMessage(message.toString())
                .setPositiveButton("Delete", (d, w) -> startDelete(files))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startDelete(final List<File> files) {
        final int total = files.size();
        runOperation("Deleting", "Preparing…", (listener, cancel) -> {
            List<String> failures = new ArrayList<>();
            for (File file : files) {
                FileUtils.checkCancel(cancel);
                try {
                    FileUtils.deleteRecursive(file, listener, cancel);
                } catch (FileUtils.CancelledException e) {
                    throw e;
                } catch (Exception e) {
                    failures.add(file.getName() + ": " + e.getMessage());
                }
            }
            if (!failures.isEmpty()) {
                throw new IOException(failures.size() + " of " + total + " failed: " + failures.get(0));
            }
        }, (cancelled, error) -> {
            if (cancelled) {
                Toast.makeText(this, "Cancelled", Toast.LENGTH_SHORT).show();
            } else if (error != null) {
                Toast.makeText(this, "Delete failed: " + error, Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Deleted " + total + (total == 1 ? " item" : " items"),
                        Toast.LENGTH_SHORT).show();
            }
            clipboard.removeAll(files);
            if (clipboard.isEmpty()) clipboardCut = false;
            afterMutation();
        });
    }

    private void compressSelected() {
        if (selected.isEmpty()) return;
        final List<File> sources = new ArrayList<>(selected);
        String name;
        if (sources.size() == 1) {
            File src = sources.get(0);
            if (src.isDirectory()) {
                name = src.getName() + ".zip";
            } else {
                String base = FileUtils.archiveBaseName(src.getName());
                name = base + ".zip";
                if (new File(currentDir, name).equals(src)) {
                    name = base + "_archive.zip";
                }
            }
        } else {
            name = "archive.zip";
        }
        final File zip = FileUtils.uniqueFile(currentDir, name, false);
        runOperation("Compressing", "Creating " + zip.getName() + "…", (listener, cancel) -> {
            FileUtils.zip(sources, zip, listener, cancel);
        }, (cancelled, error) -> {
            if (cancelled) {
                Toast.makeText(this, "Cancelled", Toast.LENGTH_SHORT).show();
                if (zip.exists()) zip.delete();
            } else if (error != null) {
                Toast.makeText(this, "Compress failed: " + error, Toast.LENGTH_LONG).show();
                if (zip.exists()) zip.delete();
            } else {
                Toast.makeText(this, "Created " + zip.getName(), Toast.LENGTH_SHORT).show();
            }
            afterMutation();
        });
    }

    private void confirmExtract(File archive) {
        int type = FileUtils.archiveType(archive.getName());
        if (type == FileUtils.ARCHIVE_NONE) {
            Toast.makeText(this, "Not a supported archive", Toast.LENGTH_SHORT).show();
            return;
        }
        File parent = archive.getParentFile();
        if (parent == null) parent = currentDir;
        String base = FileUtils.archiveBaseName(archive.getName());
        if (base.isEmpty()) base = "extracted";
        final File dest = FileUtils.uniqueFile(parent, base, true);
        final int archiveType = type;
        new AlertDialog.Builder(this)
                .setTitle("Extract archive")
                .setMessage("Extract " + archive.getName() + " into\n" + dest.getAbsolutePath() + "?")
                .setPositiveButton("Extract", (d, w) -> startExtract(archive, dest, archiveType))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startExtract(final File archive, final File dest, final int archiveType) {
        runOperation("Extracting", "Preparing…", (listener, cancel) -> {
            if (archiveType == FileUtils.ARCHIVE_ZIP) {
                FileUtils.extractZip(archive, dest, listener, cancel);
            } else {
                FileUtils.extractWithTar(archive, dest, listener, cancel);
            }
        }, (cancelled, error) -> {
            if (cancelled) {
                Toast.makeText(this, "Cancelled", Toast.LENGTH_SHORT).show();
            } else if (error != null) {
                Toast.makeText(this, "Extract failed: " + error, Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "Extracted to " + dest.getAbsolutePath(), Toast.LENGTH_SHORT).show();
            }
            afterMutation();
        });
    }

    private String validateName(String name) {
        if (name == null || name.isEmpty()) return "Name cannot be empty";
        if (name.equals(".") || name.equals("..")) return "Invalid name";
        if (name.indexOf('/') >= 0 || name.indexOf('\0') >= 0) return "Name cannot contain /";
        if (name.length() > 255) return "Name is too long";
        return null;
    }

    private void createFolderDialog() {
        if (searchMode) exitSearch();
        showInputDialog("New folder", "", "Folder name", "Create", value -> {
            String error = validateName(value);
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
                return;
            }
            File target = new File(currentDir, value);
            if (target.exists() || FileUtils.isSymlink(target)) {
                Toast.makeText(this, "A file or folder with that name already exists", Toast.LENGTH_SHORT).show();
                return;
            }
            if (target.mkdirs()) {
                Toast.makeText(this, "Created folder " + value, Toast.LENGTH_SHORT).show();
                refresh();
            } else {
                Toast.makeText(this, "Could not create folder", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void createFileDialog() {
        if (searchMode) exitSearch();
        showInputDialog("New file", "", "File name", "Create", value -> {
            String error = validateName(value);
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
                return;
            }
            File target = new File(currentDir, value);
            if (target.exists() || FileUtils.isSymlink(target)) {
                Toast.makeText(this, "A file or folder with that name already exists", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                if (target.createNewFile()) {
                    Toast.makeText(this, "Created " + value, Toast.LENGTH_SHORT).show();
                    refresh();
                } else {
                    Toast.makeText(this, "Could not create file", Toast.LENGTH_LONG).show();
                }
            } catch (IOException e) {
                Toast.makeText(this, "Could not create file: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showRenameDialog(final File file) {
        if (file == null) return;
        showInputDialog("Rename", file.getName(), "New name", "Rename", value -> {
            String error = validateName(value);
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
                return;
            }
            if (value.equals(file.getName())) return;
            File target = new File(file.getParentFile(), value);
            if (target.exists() || FileUtils.isSymlink(target)) {
                Toast.makeText(this, "A file or folder with that name already exists", Toast.LENGTH_SHORT).show();
                return;
            }
            if (file.renameTo(target)) {
                Toast.makeText(this, "Renamed to " + value, Toast.LENGTH_SHORT).show();
                afterMutation();
            } else {
                runOperation("Renaming", "Renaming…", (listener, cancel) ->
                        FileUtils.moveRecursive(file, target, listener, cancel), (cancelled, err) -> {
                    if (cancelled) {
                        Toast.makeText(this, "Cancelled", Toast.LENGTH_SHORT).show();
                    } else if (err != null) {
                        Toast.makeText(this, "Rename failed: " + err, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "Renamed to " + value, Toast.LENGTH_SHORT).show();
                    }
                    afterMutation();
                });
            }
        });
    }

    private void showSearchDialog() {
        String initial = searchMode && searchQuery != null ? searchQuery : "";
        final EditText input = makeDialogEditText(initial, "Name contains…",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Search in " + (currentDir != null ? currentDir.getName() : "folder"))
                .setView(wrapDialogView(input))
                .setPositiveButton("Search", (d, w) -> {
                    String query = input.getText().toString().trim();
                    if (query.isEmpty()) {
                        Toast.makeText(this, "Enter a search term", Toast.LENGTH_SHORT).show();
                    } else {
                        startSearch(query);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
        input.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    private void startSearch(final String query) {
        if (currentDir == null) return;
        final File root = currentDir;
        final AtomicReference<List<File>> resultsRef = new AtomicReference<>();
        runOperation("Searching", "Searching for \"" + query + "\"…", (listener, cancel) -> {
            resultsRef.set(FileUtils.search(root, query, cancel, listener));
        }, (cancelled, error) -> {
            if (cancelled) {
                Toast.makeText(this, "Search cancelled", Toast.LENGTH_SHORT).show();
                return;
            }
            if (error != null) {
                Toast.makeText(this, "Search failed: " + error, Toast.LENGTH_LONG).show();
                return;
            }
            List<File> results = resultsRef.get();
            if (results == null || results.isEmpty()) {
                Toast.makeText(this, "No matches for \"" + query + "\"", Toast.LENGTH_SHORT).show();
                return;
            }
            searchMode = true;
            searchQuery = query;
            searchResults = results;
            selected.clear();
            refresh();
            if (results.size() >= 1000) {
                Toast.makeText(this, "Showing the first 1000 matches", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showSortDialog() {
        final String[] labels = {
                "Name (A–Z)", "Name (Z–A)",
                "Size (smallest first)", "Size (largest first)",
                "Date (newest first)", "Date (oldest first)",
                "Type (A–Z)", "Type (Z–A)"
        };
        final int[] modes = {
                FileUtils.SORT_NAME, FileUtils.SORT_NAME,
                FileUtils.SORT_SIZE, FileUtils.SORT_SIZE,
                FileUtils.SORT_DATE, FileUtils.SORT_DATE,
                FileUtils.SORT_TYPE, FileUtils.SORT_TYPE
        };
        final boolean[] ascending = {true, false, true, false, false, true, true, false};
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == sortMode && ascending[i] == sortAsc) {
                checked = i;
                break;
            }
        }
        final int[] choice = {checked};
        new AlertDialog.Builder(this)
                .setTitle("Sort by")
                .setSingleChoiceItems(labels, checked, (d, which) -> choice[0] = which)
                .setPositiveButton("Apply", (d, w) -> {
                    sortMode = modes[choice[0]];
                    sortAsc = ascending[choice[0]];
                    prefs.edit().putInt(KEY_SORT_MODE, sortMode)
                            .putBoolean(KEY_SORT_ASC, sortAsc).apply();
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showGoToDialog() {
        String current = currentDir != null ? currentDir.getAbsolutePath() : "/";
        final EditText input = makeDialogEditText(current, "Absolute path",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Go to path")
                .setView(wrapDialogView(input))
                .setPositiveButton("Go", (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty()) return;
                    if (!value.startsWith("/")) {
                        Toast.makeText(this, "Enter an absolute path", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    File dir = new File(value);
                    if (!dir.exists() || !dir.isDirectory()) {
                        Toast.makeText(this, "Folder not found: " + value, Toast.LENGTH_LONG).show();
                        return;
                    }
                    navigateTo(dir);
                })
                .setNegativeButton("Cancel", null)
                .show();
        input.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    // ------------------------------------------------------------------- menus

    private void showNormalMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        menu.add(0, MENU_NEW_FOLDER, 0, "New folder");
        menu.add(0, MENU_NEW_FILE, 1, "New file");
        menu.add(0, MENU_SORT, 2, "Sort: " + FileUtils.sortLabel(sortMode, sortAsc));
        menu.add(0, MENU_HIDDEN, 3, showHidden ? "Hide hidden files" : "Show hidden files");
        MenuItem pasteItem = menu.add(0, MENU_PASTE, 4, clipboard.isEmpty()
                ? "Paste" : "Paste " + clipboard.size() + (clipboard.size() == 1 ? " item" : " items"));
        pasteItem.setEnabled(!clipboard.isEmpty() && !searchMode);
        menu.add(0, MENU_SELECT_ALL, 5, "Select all");
        menu.add(0, MENU_SEARCH, 6, "Search this folder");
        menu.add(0, MENU_GO_TO, 7, "Go to path…");
        menu.add(0, MENU_OPEN_TERMUX, 8, "Open this folder in Termux");
        menu.add(0, MENU_ADD_BOOKMARK, 9, "Bookmark this folder");
        if (isCurrentBookmarked()) {
            menu.add(0, MENU_REMOVE_BOOKMARK, 9, "Remove bookmark");
        }
        menu.add(0, MENU_REFRESH, 10, "Refresh");
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case MENU_NEW_FOLDER:
                    createFolderDialog();
                    return true;
                case MENU_NEW_FILE:
                    createFileDialog();
                    return true;
                case MENU_SORT:
                    showSortDialog();
                    return true;
                case MENU_HIDDEN:
                    showHidden = !showHidden;
                    prefs.edit().putBoolean(KEY_SHOW_HIDDEN, showHidden).apply();
                    selected.clear();
                    refresh();
                    return true;
                case MENU_PASTE:
                    pasteClipboard();
                    return true;
                case MENU_SELECT_ALL:
                    selectAll();
                    return true;
                case MENU_SEARCH:
                    showSearchDialog();
                    return true;
                case MENU_GO_TO:
                    showGoToDialog();
                    return true;
                case MENU_OPEN_TERMUX:
                    openCurrentInTermux();
                    return true;
                case MENU_ADD_BOOKMARK:
                    addCurrentBookmark();
                    return true;
                case MENU_REMOVE_BOOKMARK:
                    if (currentDir != null) removeBookmark(currentDir.getAbsolutePath());
                    return true;
                case MENU_REFRESH:
                    refresh();
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    private void showSelectionMenu(View anchor) {
        final List<File> selection = new ArrayList<>(selected);
        if (selection.isEmpty()) return;
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        if (selection.size() == 1) {
            menu.add(0, CTX_OPEN_TERMUX, 0, "Open in Termux");
        }
        menu.add(0, CTX_SHARE, 0, "Share");
        menu.add(0, CTX_ZIP, 1, "Compress to ZIP");
        if (selection.size() == 1) {
            File only = selection.get(0);
            if (FileUtils.archiveType(only.getName()) != FileUtils.ARCHIVE_NONE) {
                menu.add(0, CTX_EXTRACT, 2, "Extract archive");
            }
            if (!only.isDirectory()) {
                menu.add(0, CTX_OPEN_WITH, 3, "Open with…");
            }
            menu.add(0, CTX_RENAME, 4, "Rename…");
            menu.add(0, CTX_PROPERTIES, 5, "Properties");
        }
        menu.add(0, CTX_SELECT_ALL, 6, "Select all");
        popup.setOnMenuItemClickListener(item -> {
            File single = selection.size() == 1 ? selection.get(0) : null;
            switch (item.getItemId()) {
                case CTX_OPEN_TERMUX:
                    if (single != null) openInTermux(single);
                    return true;
                case CTX_SHARE:
                    shareSelected();
                    return true;
                case CTX_ZIP:
                    compressSelected();
                    return true;
                case CTX_EXTRACT:
                    if (single != null) confirmExtract(single);
                    return true;
                case CTX_OPEN_WITH:
                    if (single != null) openExternally(single);
                    return true;
                case CTX_RENAME:
                    if (single != null) showRenameDialog(single);
                    return true;
                case CTX_PROPERTIES:
                    if (single != null) showProperties(single);
                    return true;
                case CTX_SELECT_ALL:
                    selectAll();
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    // ----------------------------------------------------------- Termux / exit

    private void exitFileManager() {
        finish();
    }

    private void openCurrentInTermux() {
        if (searchMode) {
            Toast.makeText(this, "Exit search to open in Termux", Toast.LENGTH_SHORT).show();
            return;
        }
        if (currentDir == null) return;
        openInTermux(currentDir);
    }

    private void openSelectionInTermux() {
        if (selected.isEmpty()) {
            openCurrentInTermux();
            return;
        }
        if (selected.size() != 1) {
            Toast.makeText(this, "Select one item to open in Termux", Toast.LENGTH_SHORT).show();
            return;
        }
        openInTermux(selected.iterator().next());
    }

    private void openInTermux(File target) {
        if (target == null) return;
        if (!target.exists() && !FileUtils.isSymlink(target)) {
            Toast.makeText(this, "Item no longer exists", Toast.LENGTH_SHORT).show();
            return;
        }
        final String bash = FileUtils.TERMUX_PREFIX + "/bin/bash";
        final String prefixPath = FileUtils.TERMUX_PREFIX + "/bin";
        boolean directory = target.isDirectory();
        String workDir;
        if (directory) {
            workDir = target.getAbsolutePath();
        } else {
            File parent = target.getParentFile();
            workDir = parent == null ? FileUtils.TERMUX_HOME : parent.getAbsolutePath();
        }

        Intent intent = new Intent(ACTION_RUN_COMMAND);
        intent.setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE);
        intent.putExtra(EXTRA_RUN_COMMAND_PATH, bash);
        intent.putExtra(EXTRA_RUN_COMMAND_WORKDIR, workDir);
        intent.putExtra(EXTRA_RUN_COMMAND_BACKGROUND, false);
        intent.putExtra(EXTRA_RUN_COMMAND_SESSION_ACTION, "0");
        intent.putExtra(EXTRA_RUN_COMMAND_SHELL_NAME, directory ? "file-manager-folder" : "file-manager-file");
        intent.putExtra(EXTRA_RUN_COMMAND_SHELL_CREATE_MODE, "always");

        if (directory) {
            intent.putExtra(EXTRA_RUN_COMMAND_ARGUMENTS, new String[]{"-i"});
        } else {
            String editorScript = FileUtils.TERMUX_HOME + "/bin/termux-file-editor";
            String script = "export PATH=\"" + FileUtils.TERMUX_HOME + "/bin:"
                    + prefixPath + ":$PATH\"; "
                    + "if [ -x \"" + editorScript + "\" ]; then "
                    + "\"" + editorScript + "\" \"$1\"; "
                    + "elif [ -x \"" + prefixPath + "/micro\" ]; then "
                    + "\"" + prefixPath + "/micro\" \"$1\"; "
                    + "elif [ -x \"" + prefixPath + "/nano\" ]; then "
                    + "\"" + prefixPath + "/nano\" \"$1\"; "
                    + "else printf 'File: %s\\n' \"$1\"; fi; "
                    + "exec \"" + bash + "\" -i";
            intent.putExtra(EXTRA_RUN_COMMAND_ARGUMENTS, new String[]{
                    "-c", script, "file-manager-file", target.getAbsolutePath()
            });
        }

        try {
            startService(intent);
            Toast.makeText(this, directory
                    ? "Opening folder in Termux…" : "Opening file in Termux…",
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(TERMUX_PACKAGE);
                if (launch != null) {
                    startActivity(launch);
                    Toast.makeText(this, "Opened Termux", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Termux is not installed", Toast.LENGTH_LONG).show();
                }
            } catch (Exception ignored) {
                Toast.makeText(this, "Unable to open Termux: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // --------------------------------------------------------------- dialogs

    private EditText makeDialogEditText(String initial, String hint, int inputType) {
        EditText input = new EditText(this);
        input.setText(initial == null ? "" : initial);
        if (initial != null && !initial.isEmpty()) {
            input.setSelection(input.getText().length());
        }
        input.setHint(hint == null ? "" : hint);
        input.setHintTextColor(COLOR_MUTED);
        input.setTextColor(COLOR_TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        input.setInputType(inputType);
        input.setSingleLine(true);
        return input;
    }

    private View wrapDialogView(View view) {
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(dp(22), dp(8), dp(22), 0);
        frame.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return frame;
    }

    private void showInputDialog(String title, String initial, String hint,
                                 String positiveLabel, TextCallback callback) {
        final EditText input = makeDialogEditText(initial, hint,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrapDialogView(input))
                .setPositiveButton(positiveLabel, (d, w) -> callback.onText(input.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .show();
        input.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    private TextView addProperty(LinearLayout parent, String label, String value, boolean mono) {
        TextView labelView = new TextView(this);
        labelView.setText(label.toUpperCase(Locale.US));
        labelView.setTextColor(COLOR_MUTED);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 0) labelLp.topMargin = dp(10);
        parent.addView(labelView, labelLp);

        TextView valueView = new TextView(this);
        valueView.setText(value);
        valueView.setTextColor(COLOR_TEXT);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        if (mono) valueView.setTypeface(Typeface.MONOSPACE);
        valueView.setTextIsSelectable(true);
        valueView.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        valueLp.topMargin = dp(2);
        parent.addView(valueView, valueLp);
        return valueView;
    }

    private void showProperties(final File file) {
        if (file == null) return;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        boolean link = FileUtils.isSymlink(file);
        boolean dir = file.isDirectory();
        String linkTarget = link ? FileUtils.readLink(file) : null;
        String type;
        if (link) {
            type = "Symbolic link" + (linkTarget == null ? "" : "  →  " + linkTarget);
        } else if (dir) {
            type = "Folder";
        } else {
            type = FileUtils.mimeType(file);
        }
        String sizeText;
        if (dir) {
            File[] kids = file.listFiles();
            sizeText = kids == null ? "Folder (cannot read contents)"
                    : "Folder, " + kids.length + (kids.length == 1 ? " item" : " items");
        } else {
            sizeText = FileUtils.formatSize(file.length()) + "  ("
                    + String.format(Locale.US, "%,d", file.length()) + " bytes)";
        }

        addProperty(body, "Name", file.getName(), true);
        addProperty(body, "Path", file.getAbsolutePath(), true);
        addProperty(body, "Type", type, false);
        addProperty(body, "Size", sizeText, false);
        addProperty(body, "Modified", FileUtils.formatDate(file.lastModified())
                + "  (" + file.lastModified() + ")", false);
        addProperty(body, "Permissions", FileUtils.permissionString(file)
                + "  (" + FileUtils.permissionOctal(file) + ")", true);
        TextView shaView = null;
        if (!dir) {
            shaView = addProperty(body, "SHA-256", "Computing…", true);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setView(wrapDialogView(scroll))
                .setPositiveButton("Close", null)
                .setNeutralButton("Permissions", (d, w) -> showChmodDialog(file))
                .setNegativeButton("Copy path", (d, w) -> copyToClipboard(file.getAbsolutePath(), "Path copied"))
                .create();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        dialog.setOnDismissListener(d -> cancelled.set(true));
        dialog.show();

        if (shaView != null) {
            final TextView targetView = shaView;
            Thread thread = new Thread(() -> {
                String result;
                try {
                    result = FileUtils.sha256(file, cancelled);
                } catch (Exception e) {
                    result = e.getMessage() == null ? "Could not compute checksum" : e.getMessage();
                }
                final String finalResult = result;
                main.post(() -> {
                    if (!cancelled.get() && !isFinishing()) {
                        targetView.setText(finalResult);
                    }
                });
            }, "file-sha256");
            thread.setDaemon(true);
            thread.start();
        }
    }

    private void showChmodDialog(final File file) {
        if (file == null) return;
        final EditText input = makeDialogEditText(FileUtils.permissionOctal(file),
                "e.g. 0644", InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(4)});
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Permissions")
                .setMessage("Octal mode for " + file.getName()
                        + "\nOwner, group, other — e.g. 0644 (rw-r--r--) or 0755 (rwxr-xr-x).")
                .setView(wrapDialogView(input))
                .setPositiveButton("Apply", (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (!value.matches("[0-7]{3,4}")) {
                        Toast.makeText(this, "Use octal digits 0–7 (e.g. 644 or 755)",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    int mode = Integer.parseInt(value, 8);
                    if (FileUtils.chmod(file, mode) == 0) {
                        Toast.makeText(this, "Permissions set to "
                                + String.format(Locale.US, "%04o", mode), Toast.LENGTH_SHORT).show();
                        afterMutation();
                    } else {
                        Toast.makeText(this, "Could not change permissions", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
    }

    private void copyToClipboard(String text, String toast) {
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText("File Manager", text));
        }
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------- background tasks

    private void runOperation(String title, String initialMessage,
                              OperationBody body, OperationCallback callback) {
        if (operationRunning) return;
        operationRunning = true;
        cancelFlag.set(false);
        final ProgressDialog dialog = new ProgressDialog(this);
        dialog.setTitle(title);
        dialog.setMessage(initialMessage);
        dialog.setIndeterminate(true);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel",
                (d, which) -> cancelFlag.set(true));
        dialog.setOnCancelListener(d -> cancelFlag.set(true));
        progressDialog = dialog;
        dialog.show();

        final AtomicBoolean cancel = cancelFlag;
        final long[] lastPost = {0};
        final FileUtils.ProgressListener listener = message -> {
            long now = SystemClock.uptimeMillis();
            if (now - lastPost[0] < 90) return;
            lastPost[0] = now;
            final String text = message;
            main.post(() -> {
                if (progressDialog == dialog && dialog.isShowing()) {
                    dialog.setMessage(text);
                }
            });
        };

        io.execute(() -> {
            boolean cancelled = false;
            String error = null;
            try {
                body.run(listener, cancel);
            } catch (FileUtils.CancelledException e) {
                cancelled = true;
            } catch (Exception e) {
                if (cancel.get()) {
                    cancelled = true;
                } else {
                    error = e.getMessage() == null || e.getMessage().isEmpty()
                            ? e.getClass().getSimpleName() : e.getMessage();
                }
            }
            final boolean wasCancelled = cancelled;
            final String finalError = error;
            main.post(() -> {
                if (progressDialog == dialog) {
                    try {
                        dialog.dismiss();
                    } catch (Exception ignored) {
                    }
                    progressDialog = null;
                }
                operationRunning = false;
                if (isFinishing() || isDestroyed()) return;
                if (callback != null) callback.onComplete(wasCancelled, finalError);
            });
        });
    }

    // ------------------------------------------------------------- permissions

    private boolean isExternalPath(String path) {
        return path.startsWith("/storage/") || path.equals("/sdcard")
                || path.startsWith("/sdcard/") || path.startsWith("/mnt/sdcard");
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStorageAccess(File dir) {
        if (dir == null) return;
        pendingPermissionPath = dir.getAbsolutePath();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            new AlertDialog.Builder(this)
                    .setTitle("All files access")
                    .setMessage("To browse and manage files on shared storage, allow "
                            + "\"All files access\" for Termux:MultiSplit in the next screen.")
                    .setPositiveButton("Grant", (d, w) -> {
                        try {
                            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                            intent.setData(Uri.parse("package:" + getPackageName()));
                            startActivity(intent);
                        } catch (Exception e) {
                            try {
                                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                            } catch (Exception ignored) {
                                pendingPermissionPath = null;
                                Toast.makeText(this, "Cannot open all-files access settings",
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    })
                    .setNegativeButton("Cancel", (d, w) -> pendingPermissionPath = null)
                    .setOnCancelListener(d -> pendingPermissionPath = null)
                    .show();
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            }, REQ_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_STORAGE) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        String pending = pendingPermissionPath;
        pendingPermissionPath = null;
        if (granted && pending != null) {
            navigateTo(new File(pending));
        } else if (!granted) {
            Toast.makeText(this, "Storage permission denied", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingPermissionPath != null) {
            if (hasStorageAccess()) {
                String path = pendingPermissionPath;
                pendingPermissionPath = null;
                File dir = new File(path);
                if (dir.exists() && dir.isDirectory()) {
                    navigateTo(dir);
                    firstResume = false;
                    return;
                }
            } else if (!firstResume) {
                pendingPermissionPath = null;
                Toast.makeText(this, "All files access was not granted", Toast.LENGTH_LONG).show();
            }
        }
        if (!firstResume && !operationRunning && currentDir != null) {
            refresh();
        }
        firstResume = false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (currentDir != null) {
            prefs.edit().putString(KEY_LAST_PATH, currentDir.getAbsolutePath()).apply();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (currentDir != null) {
            outState.putString("current_dir", currentDir.getAbsolutePath());
        }
    }

    @Override
    protected void onDestroy() {
        cancelFlag.set(true);
        if (progressDialog != null) {
            try {
                progressDialog.dismiss();
            } catch (Exception ignored) {
            }
            progressDialog = null;
        }
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (!selected.isEmpty()) {
            clearSelection();
            return;
        }
        if (searchMode) {
            exitSearch();
            return;
        }
        if (currentDir != null) {
            File parent = currentDir.getParentFile();
            if (parent != null && !parent.equals(currentDir)) {
                navigateTo(parent);
                return;
            }
        }
        super.onBackPressed();
    }
}
