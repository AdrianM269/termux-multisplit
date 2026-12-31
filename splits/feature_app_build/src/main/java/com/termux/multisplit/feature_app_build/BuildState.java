package com.termux.multisplit.feature_app_build;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Shared in-process state between the build activity, service, and install receiver. */
final class BuildState {
    static final Object LOCK = new Object();

    private static final String PREFS = "app_build_state";
    private static final String KEY_STATUS = "status";
    private static final String KEY_OUTPUT = "output_path";
    private static final String KEY_LOG = "log";
    private static final String KEY_INSTALL_STATUS = "install_status";
    private static final String KEY_OUTPUTS_SHOWN = "outputs_shown";

    static boolean running;
    static String status = "";
    static List<String> outputPaths = new ArrayList<>();
    static String log = "";

    static boolean installing;
    static String installStatus = "";
    /** Whether the APK path lines are shown; a clear hides them until the next build. */
    static boolean outputsShown = true;

    private static SharedPreferences prefs;
    private static boolean loaded;
    private static Context appContext;

    private BuildState() {
    }

    static void init(Context context) {
        synchronized (LOCK) {
            appContext = context.getApplicationContext();
            prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!loaded && !running && !installing) {
                loaded = true;
                status = prefs.getString(KEY_STATUS, "");
                if ("Ready".equals(status)) status = "";
                outputPaths = splitOutputs(prefs.getString(KEY_OUTPUT, ""));
                log = prefs.getString(KEY_LOG, "");
                installStatus = prefs.getString(KEY_INSTALL_STATUS, "");
                outputsShown = prefs.getBoolean(KEY_OUTPUTS_SHOWN, true);
            }
        }
    }

    private static void saveLocked() {
        if (prefs == null) return;
        prefs.edit()
            .putString(KEY_STATUS, status)
            .putString(KEY_OUTPUT, joinOutputs(outputPaths))
            .putString(KEY_LOG, log)
            .putString(KEY_INSTALL_STATUS, installStatus)
            .putBoolean(KEY_OUTPUTS_SHOWN, outputsShown)
            .apply();
    }

    private static String joinOutputs(List<String> paths) {
        StringBuilder builder = new StringBuilder();
        if (paths != null) {
            for (String path : paths) {
                if (path == null || path.isEmpty()) continue;
                if (builder.length() > 0) builder.append('\n');
                builder.append(path);
            }
        }
        return builder.toString();
    }

    private static List<String> splitOutputs(String raw) {
        List<String> result = new ArrayList<>();
        if (raw != null && !raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                if (!line.isEmpty()) result.add(line);
            }
        }
        return result;
    }

    static void reset(String initialStatus) {
        synchronized (LOCK) {
            running = true;
            status = initialStatus;
            outputPaths = new ArrayList<>();
            log = "";
            installStatus = "";
            loaded = true;
            saveLocked();
        }
    }

    static void appendLog(String text) {
        synchronized (LOCK) {
            log = log + text;
            if (log.length() > 200000) {
                log = log.substring(log.length() - 200000);
            }
        }
    }

    /** Clears the displayed log, status and APK path lines; outputs stay for Install. */
    static void clearLog() {
        synchronized (LOCK) {
            log = "";
            status = "";
            installStatus = "";
            outputsShown = false;
            saveLocked();
        }
    }

    static void finish(boolean success, String message, String output) {
        List<String> outputs = new ArrayList<>();
        if (output != null && !output.isEmpty()) outputs.add(output);
        finish(success, message, outputs);
    }

    static void finish(boolean success, String message, List<String> outputs) {
        synchronized (LOCK) {
            running = false;
            status = message;
            outputPaths = outputs == null ? new ArrayList<>() : new ArrayList<>(outputs);
            outputsShown = true;
            saveLocked();
        }
    }

    static boolean areOutputsShown() {
        synchronized (LOCK) {
            return outputsShown;
        }
    }

    static String getStatus() {
        synchronized (LOCK) {
            return status;
        }
    }

    static String getOutputPath() {
        synchronized (LOCK) {
            return outputPaths.isEmpty() ? "" : outputPaths.get(0);
        }
    }

    static List<String> getOutputPaths() {
        synchronized (LOCK) {
            return new ArrayList<>(outputPaths);
        }
    }

    static String getLog() {
        synchronized (LOCK) {
            return log;
        }
    }

    static boolean isRunning() {
        synchronized (LOCK) {
            return running;
        }
    }

    static void startInstall(String message) {
        synchronized (LOCK) {
            installing = true;
            installStatus = message;
            saveLocked();
        }
    }

    static void setInstallStatus(String message) {
        synchronized (LOCK) {
            installStatus = message;
            saveLocked();
        }
    }

    static void finishInstall(boolean success, String message) {
        synchronized (LOCK) {
            installing = false;
            installStatus = message;
            saveLocked();
        }
    }

    static boolean isInstalling() {
        synchronized (LOCK) {
            return installing;
        }
    }

    static String getInstallStatus() {
        synchronized (LOCK) {
            return installStatus;
        }
    }
}
