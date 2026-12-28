package com.termux.multisplit.feature_github;

import android.os.Build;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Runs git/gh in the Termux environment under the shared Android UID. */
final class TermuxShell {

    static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    static final String TERMUX_PREFIX = "/data/data/com.termux/files/usr";
    static final String GH = TERMUX_PREFIX + "/bin/gh";
    static final String GIT = TERMUX_PREFIX + "/bin/git";
    static final String BASH = TERMUX_PREFIX + "/bin/bash";

    private static final int MAX_OUTPUT_BYTES = 4 * 1024 * 1024;

    private TermuxShell() {
    }

    static final class Result {
        final int exitCode;
        final String output;
        final boolean timedOut;

        Result(int exitCode, String output, boolean timedOut) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
            this.timedOut = timedOut;
        }

        boolean ok() {
            return exitCode == 0 && !timedOut;
        }

        String outputTrimmed() {
            return output.trim();
        }

        String failureText() {
            String out = outputTrimmed();
            if (timedOut) {
                return out.isEmpty() ? "The command timed out." : "The command timed out.\n\n" + out;
            }
            if (!out.isEmpty()) {
                return out;
            }
            return "Command exited with code " + exitCode + ".";
        }
    }

    static Result run(File workDir, long timeoutSeconds, String... command) {
        return run(workDir, timeoutSeconds, toList(command));
    }

    static Result run(File workDir, long timeoutSeconds, List<String> command) {
        if (command == null || command.isEmpty()) {
            return new Result(1, "Empty command.", false);
        }
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(new ArrayList<>(command));
            File dir = workDir;
            if (dir == null || !dir.isDirectory()) {
                dir = new File(TERMUX_HOME);
            }
            builder.directory(dir);
            builder.redirectErrorStream(true);
            configureEnvironment(builder.environment());

            process = builder.start();
            final Process started = process;
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                byte[] chunk = new byte[8192];
                try (InputStream in = started.getInputStream()) {
                    int read;
                    while ((read = in.read(chunk)) != -1) {
                        if (buffer.size() < MAX_OUTPUT_BYTES) {
                            int allowed = Math.min(read, MAX_OUTPUT_BYTES - buffer.size());
                            buffer.write(chunk, 0, allowed);
                        }
                    }
                } catch (IOException ignored) {
                    // Process ended or was killed.
                }
            }, "github-shell-reader");
            reader.setDaemon(true);
            reader.start();

            long deadline = SystemClock.elapsedRealtime() + Math.max(1L, timeoutSeconds) * 1000L;
            boolean finished = false;
            boolean timedOut = false;
            while (!finished) {
                if (hasExited(process)) {
                    finished = true;
                    break;
                }
                if (Thread.currentThread().isInterrupted()) {
                    timedOut = true;
                    break;
                }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    timedOut = true;
                    break;
                }
                SystemClock.sleep(40);
            }

            if (!finished) {
                process.destroy();
                if (!waitForExit(process, 400) && Build.VERSION.SDK_INT >= 26) {
                    process.destroyForcibly();
                    waitForExit(process, 800);
                }
            }

            try {
                reader.join(1200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            int exit = -1;
            if (finished || hasExited(process)) {
                try {
                    exit = process.exitValue();
                } catch (IllegalThreadStateException ignored) {
                    exit = -1;
                }
            }
            String output = cleanOutput(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            if (buffer.size() >= MAX_OUTPUT_BYTES) {
                output += "\n… output truncated …";
            }
            return new Result(exit, output, timedOut);
        } catch (IOException e) {
            String message = e.getMessage() == null ? e.toString() : e.getMessage();
            return new Result(127, "Unable to run " + command.get(0) + ": " + message, false);
        } finally {
            if (process != null && !hasExited(process)) {
                if (Build.VERSION.SDK_INT >= 26) process.destroyForcibly();
                else process.destroy();
            }
        }
    }

    private static boolean hasExited(Process process) {
        try {
            process.exitValue();
            return true;
        } catch (IllegalThreadStateException e) {
            return false;
        }
    }

    private static boolean waitForExit(Process process, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!hasExited(process)) {
            if (SystemClock.elapsedRealtime() >= deadline) return false;
            SystemClock.sleep(40);
        }
        return true;
    }

    private static List<String> toList(String... command) {
        List<String> list = new ArrayList<>();
        if (command != null) {
            for (String part : command) {
                if (part != null) list.add(part);
            }
        }
        return list;
    }

    static void configureEnvironment(Map<String, String> env) {
        env.put("HOME", TERMUX_HOME);
        env.put("PREFIX", TERMUX_PREFIX);
        env.put("PATH", TERMUX_PREFIX + "/bin:" + TERMUX_HOME + "/bin:/system/bin:/system/xbin");
        env.put("LD_LIBRARY_PATH", TERMUX_PREFIX + "/lib");
        env.put("TMPDIR", TERMUX_PREFIX + "/tmp");
        env.put("LANG", "en_US.UTF-8");
        env.put("LC_ALL", "C.UTF-8");
        env.put("TERM", "dumb");
        env.put("COLUMNS", "120");

        env.put("NO_COLOR", "1");
        env.put("CLICOLOR", "0");
        env.put("GH_NO_UPDATE_NOTIFIER", "1");
        env.put("GH_PROMPT_DISABLED", "1");
        env.put("GH_FORCE_TTY", "0");
        env.put("GH_PAGER", "cat");
        env.put("PAGER", "cat");
        env.put("GIT_PAGER", "cat");
        env.put("GIT_TERMINAL_PROMPT", "0");
        env.put("GIT_EDITOR", "true");
        env.put("GIT_SEQUENCE_EDITOR", "true");

        File cert = new File(TERMUX_PREFIX, "etc/tls/cert.pem");
        if (cert.isFile()) {
            env.put("SSL_CERT_FILE", cert.getAbsolutePath());
            env.put("CURL_CA_BUNDLE", cert.getAbsolutePath());
            env.put("GIT_SSL_CAINFO", cert.getAbsolutePath());
        }

        // Never let an inherited Git repository override the selected working tree.
        env.remove("GIT_DIR");
        env.remove("GIT_WORK_TREE");
        env.remove("GIT_INDEX_FILE");
        env.remove("GIT_OBJECT_DIRECTORY");
        env.remove("GIT_ALTERNATE_OBJECT_DIRECTORIES");
        env.remove("GIT_COMMON_DIR");
    }

    static String cleanOutput(String raw) {
        if (raw == null) return "";
        String noCr = raw.replace("\r\n", "\n").replace('\r', '\n');
        // Strip ANSI CSI escape sequences in case a tool emits color anyway.
        return noCr.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "");
    }
}
