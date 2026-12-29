package com.termux.multisplit.feature_shizuku;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.termux.multisplit.ShizukuBridge;

/**
 * Shizuku status and authorization screen. The privileged installer itself lives in the base
 * app; this split exposes its status, permission request, and a shortcut to Shizuku Manager.
 */
public final class ShizukuActivity extends Activity {
    private static final int TEXT = Color.parseColor("#F3F4F6");
    private static final int MUTED = Color.parseColor("#9CA3AF");
    private static final int SURFACE = Color.parseColor("#161616");
    private static final int BORDER = Color.parseColor("#333333");

    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView back = new TextView(this);
        back.setText("< Back");
        back.setTextColor(TEXT);
        back.setTextSize(15f);
        back.setPadding(dp(8), dp(8), dp(8), dp(8));
        back.setOnClickListener(v -> finish());
        topBar.addView(back);

        TextView title = new TextView(this);
        title.setText("Shizuku");
        title.setTextColor(TEXT);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMarginStart(dp(8));
        topBar.addView(title, titleParams);
        page.addView(topBar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        page.addView(divider, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(24), dp(24), dp(24), dp(24));
        content.setBackgroundColor(Color.BLACK);

        TextView heading = new TextView(this);
        heading.setText("Shizuku privileged bridge");
        heading.setTextColor(TEXT);
        heading.setTextSize(18f);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setGravity(Gravity.CENTER);
        content.addView(heading);

        TextView description = new TextView(this);
        description.setText("MultiSplit's base app includes the Shizuku installer bridge. "
            + "Authorize it here when Shizuku is running to install package sets, splits, "
            + "and downgrades directly without the separate Shizuku Package Installer app.");
        description.setTextColor(MUTED);
        description.setTextSize(13f);
        description.setGravity(Gravity.CENTER);
        description.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descriptionParams.topMargin = dp(10);
        content.addView(description, descriptionParams);

        statusView = new TextView(this);
        statusView.setTextColor(TEXT);
        statusView.setTextSize(13f);
        statusView.setGravity(Gravity.CENTER);
        statusView.setLineSpacing(0f, 1.15f);
        statusView.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable card = new GradientDrawable();
        card.setColor(SURFACE);
        card.setCornerRadius(dp(12));
        card.setStroke(dp(1), BORDER);
        statusView.setBackground(card);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(16);
        content.addView(statusView, statusParams);

        LinearLayout.LayoutParams requestParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        requestParams.topMargin = dp(16);
        Button request = new Button(this);
        request.setText("Request Shizuku permission");
        request.setAllCaps(false);
        request.setTextColor(TEXT);
        request.setTextSize(14f);
        request.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable requestBg = new GradientDrawable();
        requestBg.setColor(Color.parseColor("#252525"));
        requestBg.setCornerRadius(dp(12));
        requestBg.setStroke(dp(1), BORDER);
        request.setBackground(requestBg);
        if (Build.VERSION.SDK_INT >= 21) request.setStateListAnimator(null);
        request.setOnClickListener(v -> requestPermission());
        content.addView(request, requestParams);

        LinearLayout.LayoutParams managerParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        managerParams.topMargin = dp(10);
        Button manager = new Button(this);
        manager.setText("Open Shizuku Manager");
        manager.setAllCaps(false);
        manager.setTextColor(TEXT);
        manager.setTextSize(14f);
        manager.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable managerBg = new GradientDrawable();
        managerBg.setColor(Color.parseColor("#252525"));
        managerBg.setCornerRadius(dp(12));
        managerBg.setStroke(dp(1), BORDER);
        manager.setBackground(managerBg);
        if (Build.VERSION.SDK_INT >= 21) manager.setStateListAnimator(null);
        manager.setOnClickListener(v -> {
            if (!ShizukuBridge.openManager(this)) {
                Toast.makeText(this, "Shizuku Manager is not installed.",
                    Toast.LENGTH_LONG).show();
            }
        });
        content.addView(manager, managerParams);

        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        refreshParams.topMargin = dp(10);
        Button refresh = new Button(this);
        refresh.setText("Refresh status");
        refresh.setAllCaps(false);
        refresh.setTextColor(TEXT);
        refresh.setTextSize(14f);
        refresh.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable refreshBg = new GradientDrawable();
        refreshBg.setColor(Color.parseColor("#252525"));
        refreshBg.setCornerRadius(dp(12));
        refreshBg.setStroke(dp(1), BORDER);
        refresh.setBackground(refreshBg);
        if (Build.VERSION.SDK_INT >= 21) refresh.setStateListAnimator(null);
        refresh.setOnClickListener(v -> {
            ShizukuBridge.refreshStatus(this);
            refreshStatus();
        });
        content.addView(refresh, refreshParams);

        scroll.addView(content, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(page);
        ShizukuBridge.warmUp(getApplicationContext());
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ShizukuBridge.warmUp(getApplicationContext());
        refreshStatus();
    }

    private void requestPermission() {
        if (!ShizukuBridge.isManagerInstalled(this)) {
            Toast.makeText(this, "Install Shizuku Manager first.", Toast.LENGTH_LONG).show();
            return;
        }
        if (!ShizukuBridge.isBinderAlive()) {
            Toast.makeText(this, "Start Shizuku in Shizuku Manager first.",
                Toast.LENGTH_LONG).show();
            return;
        }
        ShizukuBridge.requestPermission(ShizukuBridge.PERMISSION_REQUEST_CODE, granted -> {
            Toast.makeText(this,
                granted ? "Shizuku permission granted." : "Shizuku permission denied.",
                Toast.LENGTH_LONG).show();
            ShizukuBridge.refreshStatus(this);
            refreshStatus();
        });
    }

    private void refreshStatus() {
        statusView.setText(ShizukuBridge.statusText(this));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
