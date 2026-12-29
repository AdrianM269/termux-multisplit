package com.termux.multisplit;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Looper;
import android.util.Log;

import rikka.shizuku.Shizuku;

/**
 * Public entry point for MultiSplit's built-in Shizuku privileged installer.
 *
 * When Shizuku Manager is running and this app is authorized, package-set updates, split
 * installs/removals, downgrades and built APK installs are committed through Shizuku instead of
 * requiring the separate Shizuku Package Installer app or system confirmation dialogs.
 */
public final class ShizukuBridge {
    private static final String TAG = "ShizukuBridge";

    public static final String MANAGER_PACKAGE = "moe.shizuku.privileged.api";
    public static final String API_PERMISSION = "moe.shizuku.manager.permission.API_V23";
    public static final int PERMISSION_REQUEST_CODE = 4201;

    private static final Object BINDER_LOCK = new Object();
    private static boolean binderRequestRunning;

    public interface PermissionCallback {
        void onResult(boolean granted);
    }

    private ShizukuBridge() {
    }

    public static boolean isManagerInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo(MANAGER_PACKAGE, 0);
            return true;
        } catch (Throwable throwable) {
            return false;
        }
    }

    public static String getManagerVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(MANAGER_PACKAGE, 0);
            return info.versionName;
        } catch (Throwable throwable) {
            return null;
        }
    }

    public static boolean isBinderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable throwable) {
            return false;
        }
    }

    public static boolean isPermissionGranted() {
        if (!isBinderAlive()) return false;
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable throwable) {
            return false;
        }
    }

    public static boolean hasInstallPermission() {
        if (!isPermissionGranted()) return false;
        try {
            return Shizuku.checkRemotePermission(Manifest.permission.INSTALL_PACKAGES)
                == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable throwable) {
            return false;
        }
    }

    /** Non-blocking readiness check; initializes the binder wrapper if already authorized. */
    public static boolean isPrivilegedReady(Context context) {
        if (!isPermissionGranted() || !hasInstallPermission()) return false;
        if (!ShizukuBinder.init(context)) return false;
        initializeSettings(context);
        return true;
    }

    /**
     * Asks Shizuku Manager for the binder on a background thread when the app process started
     * before the binder was delivered. Safe to call from the main thread.
     */
    public static void warmUp(Context context) {
        if (isBinderAlive() || !isManagerInstalled(context)) return;
        final Context appContext = context.getApplicationContext() == null
            ? context : context.getApplicationContext();
        synchronized (BINDER_LOCK) {
            if (binderRequestRunning) return;
            binderRequestRunning = true;
        }
        Thread thread = new Thread(() -> {
            try {
                ShizukuBinderProvider.waitForBinder(appContext);
            } catch (Throwable throwable) {
                Log.w(TAG, "Waiting for Shizuku binder failed", throwable);
            } finally {
                synchronized (BINDER_LOCK) {
                    binderRequestRunning = false;
                }
            }
        }, "shizuku-binder-request");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Prepares the privileged installer, waiting briefly for the Shizuku binder if the manager is
     * installed but the binder has not been delivered yet. On the main thread the wait is done in
     * the background instead so the UI is never blocked.
     */
    public static boolean prepare(Context context) {
        if (!isBinderAlive()) {
            if (!isManagerInstalled(context)) return false;
            if (Looper.myLooper() == Looper.getMainLooper()) {
                warmUp(context);
                return false;
            }
            try {
                ShizukuBinderProvider.waitForBinder(context);
            } catch (Throwable throwable) {
                Log.w(TAG, "Waiting for Shizuku binder failed", throwable);
            }
        }
        return isPrivilegedReady(context);
    }

    private static void initializeSettings(Context context) {
        try {
            ShizukuBinder.disableAdbVerify(context);
        } catch (Throwable throwable) {
            Log.w(TAG, "disableAdbVerify failed", throwable);
        }
        try {
            ShizukuBinder.disableVerificationForUid();
        } catch (Throwable throwable) {
            Log.w(TAG, "disableVerificationForUid failed", throwable);
        }
    }

    public static String statusText(Context context) {
        StringBuilder status = new StringBuilder();
        boolean installed = isManagerInstalled(context);
        if (installed) {
            String version = getManagerVersion(context);
            status.append("Shizuku Manager: installed")
                .append(version == null || version.isEmpty() ? "" : " (v" + version + ")");
        } else {
            status.append("Shizuku Manager: not installed");
        }
        status.append('\n');

        boolean binder = isBinderAlive();
        status.append("Shizuku service: ").append(binder ? "running" : "not running");
        status.append('\n');

        if (!binder) {
            status.append("App permission: unavailable\n");
            status.append("Shell install permission: unavailable\n");
            status.append("Privileged installer: unavailable");
            return status.toString();
        }

        boolean permission = isPermissionGranted();
        status.append("App permission: ")
            .append(permission ? "granted" : "not granted").append('\n');
        boolean remote = hasInstallPermission();
        status.append("Shell install permission: ")
            .append(remote ? "granted" : (permission ? "not granted" : "unavailable"))
            .append('\n');
        boolean ready = permission && remote && ShizukuBinder.init(context);
        if (ready) initializeSettings(context);
        status.append("Privileged installer: ")
            .append(ready ? "ready" : (permission && remote ? "initialization failed" : "not ready"));
        return status.toString();
    }

    public static void refreshStatus(Context context) {
        if (isBinderAlive() && isPermissionGranted() && hasInstallPermission()) {
            if (ShizukuBinder.init(context)) initializeSettings(context);
        }
    }

    public static void requestPermission(int requestCode, final PermissionCallback callback) {
        if (!isBinderAlive()) {
            if (callback != null) callback.onResult(false);
            return;
        }
        final Shizuku.OnRequestPermissionResultListener listener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int code, int grantResult) {
                    if (code != requestCode) return;
                    Shizuku.removeRequestPermissionResultListener(this);
                    if (callback != null) {
                        callback.onResult(grantResult == PackageManager.PERMISSION_GRANTED);
                    }
                }
            };
        Shizuku.addRequestPermissionResultListener(listener);
        try {
            Shizuku.requestPermission(requestCode);
        } catch (Throwable throwable) {
            Log.w(TAG, "Shizuku permission request failed", throwable);
            Shizuku.removeRequestPermissionResultListener(listener);
            if (callback != null) callback.onResult(false);
        }
    }

    public static boolean openManager(Context context) {
        try {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(MANAGER_PACKAGE);
            if (intent == null) return false;
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable throwable) {
            return false;
        }
    }

    public static PackageInstaller getPackageInstaller(Context context) {
        return ShizukuBinder.getInstaller(context);
    }

    public static boolean isPrivilegedActive() {
        return ShizukuBinder.isInitialized();
    }

    /** Applies the hidden install flags used by the Shizuku Package Installer. */
    public static void configurePrivilegedSession(Context context,
                                                  PackageInstaller.SessionParams params,
                                                  String packageName,
                                                  boolean allowDowngrade) {
        params.setAppPackageName(packageName);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                params.setDontKillApp(true);
                params.setInstallReason(PackageManager.INSTALL_REASON_USER);
            }
        } catch (Throwable ignored) {
            // The install flag is also set below.
        }
        try {
            params.setInstallerPackageName(context.getPackageName());
        } catch (Throwable ignored) {
            // Installer attribution is optional for local package installs.
        }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE);
            } catch (Throwable ignored) {
                // Package source is informational only.
            }
        }
        ShizukuBinder.applyInstallFlags(params, allowDowngrade);
    }

    public static void wrapSession(PackageInstaller.Session session) {
        ShizukuBinder.wrap(session);
    }

    public static void beforeCommit(String packageName) {
        ShizukuBinder.addDeveloperVerificationExperiment(packageName);
    }

    public static boolean handlePendingUserAction(int sessionId) {
        return ShizukuBinder.setPermissionsResult(sessionId);
    }
}
