package com.termux.multisplit.feature_github;

import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Git and GitHub CLI operations. All commands are executed without a shell. */
final class GitService {

    static final long TIMEOUT_LOCAL = 35;
    static final long TIMEOUT_NETWORK = 180;
    static final long TIMEOUT_GH = 60;
    static final long TIMEOUT_UPLOAD = 600;

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final int MAX_UNTRACKED_PREVIEW = 400 * 1024;

    private GitService() {
    }

    static final class RepoInfo {
        String root;
        String branch = "HEAD";
        String upstream;
        boolean hasHead;
        boolean hasUpstream;
        boolean detached;
        int ahead;
        int behind;
        int dirtyCount;
        int stagedCount;
        int unstagedCount;
        String lastName;
        String lastHash;
        String lastSubject;
        String lastAuthor;
        String lastDate;
        String remoteName;
        String remoteUrl;
        String repoSlug;
        String webUrl;
        String defaultBranch = "main";

        String displayName() {
            if (repoSlug != null && !repoSlug.isEmpty()) return repoSlug;
            File rootFile = new File(root == null ? "" : root);
            return rootFile.getName().isEmpty() ? String.valueOf(root) : rootFile.getName();
        }
    }

    static final class StatusItem {
        String path;
        String origPath;
        char x;
        char y;

        boolean conflict() {
            return x == 'U' || y == 'U' || (x == 'A' && y == 'A') || (x == 'D' && y == 'D');
        }

        boolean untracked() {
            return x == '?' && y == '?';
        }

        boolean staged() {
            return !untracked() && !conflict() && x != ' ' && x != '!';
        }

        boolean hasUnstaged() {
            return !untracked() && !conflict() && y != ' ' && y != '!';
        }

        char code() {
            if (conflict()) return 'U';
            if (untracked()) return '?';
            if (x != ' ' && x != '!') return x;
            if (y != ' ' && y != '!') return y;
            return 'M';
        }

        String stateLabel() {
            if (conflict()) return "Conflict";
            if (untracked()) return "Untracked";
            boolean st = staged();
            boolean un = hasUnstaged();
            if (st && un) return "Staged + unstaged";
            if (st) return "Staged";
            if (x == 'R' || y == 'R') return "Renamed";
            if (x == 'D' || y == 'D') return "Deleted";
            if (x == 'A') return "Added";
            if (x == 'M' || y == 'M') return "Modified";
            return "Changed";
        }

        String displayPath() {
            if (origPath != null && !origPath.isEmpty() && !origPath.equals(path)) {
                return path + "  ←  " + origPath;
            }
            return path;
        }
    }

    static final class Commit {
        String hash;
        String shortHash;
        String subject;
        String author;
        String date;
    }

    static final class Branch {
        String name;
        boolean current;
        boolean remote;
        String upstream;
    }

    static final class PrItem {
        int number;
        String title;
        String author;
        String headRef;
        boolean draft;
        String updatedAt;
        String reviewDecision;
        String url;
    }

    static final class IssueItem {
        int number;
        String title;
        String author;
        String labels;
        String updatedAt;
        String url;
    }

    static final class ReleaseAsset {
        String name;
        long size;
        int downloads;
        String url;
    }

    static final class ReleaseItem {
        String tagName;
        String name;
        boolean draft;
        boolean prerelease;
        String createdAt;
        String publishedAt;
        String url;
        String targetCommitish;
        String body;
        String author;
        List<ReleaseAsset> assets = new ArrayList<>();

        String displayName() {
            return name == null || name.trim().isEmpty() ? tagName : name;
        }

        String dateLabel() {
            if (publishedAt != null && !publishedAt.isEmpty()) return publishedAt;
            return createdAt == null ? "" : createdAt;
        }
    }

    static final class AuthInfo {
        boolean loggedIn;
        String account;
        String output;
    }

    static final class RepoSnapshot {
        RepoInfo info;
        List<StatusItem> status = new ArrayList<>();
        List<Commit> commits = new ArrayList<>();
        String userName;
        String userEmail;
    }

    // ------------------------------------------------------------ command helpers

    private static List<String> gitArgs(String root, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(TermuxShell.GIT);
        if (root != null) {
            cmd.add("-C");
            cmd.add(root);
        }
        Collections.addAll(cmd, args);
        return cmd;
    }

    private static List<String> ghArgs(String root, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(TermuxShell.GH);
        Collections.addAll(cmd, args);
        return cmd;
    }

    static TermuxShell.Result git(String root, long timeoutSeconds, String... args) {
        return TermuxShell.run(root == null ? null : new File(root), timeoutSeconds, gitArgs(root, args));
    }

    static TermuxShell.Result gh(String root, long timeoutSeconds, String... args) {
        return TermuxShell.run(root == null ? null : new File(root), timeoutSeconds, ghArgs(root, args));
    }

    static String expandUserPath(String raw) {
        String path = raw == null ? "" : raw.trim();
        if (path.equals("~")) return TermuxShell.TERMUX_HOME;
        if (path.startsWith("~/")) return TermuxShell.TERMUX_HOME + path.substring(1);
        if (!path.startsWith("/")) return new File(TermuxShell.TERMUX_HOME, path).getAbsolutePath();
        return path;
    }

    static TermuxShell.Result resolveRoot(String rawPath) {
        String expanded = expandUserPath(rawPath);
        File dir = new File(expanded);
        if (!dir.exists()) {
            return new TermuxShell.Result(1, "Folder does not exist: " + expanded, false);
        }
        if (!dir.isDirectory()) {
            dir = dir.getParentFile();
        }
        if (dir == null || !dir.isDirectory()) {
            return new TermuxShell.Result(1, "Not a folder: " + expanded, false);
        }
        TermuxShell.Result result = TermuxShell.run(dir, TIMEOUT_LOCAL,
                TermuxShell.GIT, "rev-parse", "--show-toplevel");
        if (!result.ok()) {
            return new TermuxShell.Result(result.exitCode,
                    "This folder is not inside a Git repository.\n\n" + result.failureText(),
                    result.timedOut);
        }
        String root = result.outputTrimmed();
        if (root.isEmpty() || !new File(root).isDirectory()) {
            return new TermuxShell.Result(1, "Git did not return a valid repository root.", false);
        }
        return new TermuxShell.Result(0, root, false);
    }

    // ------------------------------------------------------------ snapshot loading

    static RepoSnapshot loadSnapshot(String rawPath) throws IOException {
        TermuxShell.Result resolved = resolveRoot(rawPath);
        if (!resolved.ok()) {
            throw new IOException(resolved.failureText());
        }
        return loadSnapshotFromRoot(resolved.outputTrimmed());
    }

    private static RepoSnapshot loadSnapshotFromRoot(String root) {
        RepoSnapshot snapshot = new RepoSnapshot();
        RepoInfo info = new RepoInfo();
        info.root = root;
        snapshot.info = info;

        TermuxShell.Result branch = git(root, TIMEOUT_LOCAL, "symbolic-ref", "--quiet", "--short", "HEAD");
        if (branch.ok() && !branch.outputTrimmed().isEmpty()) {
            info.branch = branch.outputTrimmed();
        } else {
            info.detached = true;
            info.branch = "detached";
        }

        TermuxShell.Result head = git(root, TIMEOUT_LOCAL, "rev-parse", "--verify", "--quiet", "HEAD");
        info.hasHead = head.ok();

        TermuxShell.Result upstream = git(root, TIMEOUT_LOCAL,
                "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}");
        if (upstream.ok() && !upstream.outputTrimmed().isEmpty()) {
            info.hasUpstream = true;
            info.upstream = upstream.outputTrimmed();
            if (info.hasHead) {
                TermuxShell.Result counts = git(root, TIMEOUT_LOCAL,
                        "rev-list", "--left-right", "--count", "HEAD...@{u}");
                if (counts.ok()) {
                    String[] parts = counts.outputTrimmed().split("\\s+");
                    if (parts.length >= 2) {
                        try {
                            info.ahead = Integer.parseInt(parts[0]);
                            info.behind = Integer.parseInt(parts[1]);
                        } catch (NumberFormatException ignored) {
                            // Leave counts at zero.
                        }
                    }
                }
            }
        }

        if (info.hasHead) {
            TermuxShell.Result last = git(root, TIMEOUT_LOCAL, "log", "-1",
                    "--date=short", "--format=%h%x1f%s%x1f%an%x1f%ad");
            if (last.ok()) {
                String[] fields = last.outputTrimmed().split("\u001f", -1);
                info.lastHash = field(fields, 0);
                info.lastSubject = field(fields, 1);
                info.lastAuthor = field(fields, 2);
                info.lastDate = field(fields, 3);
            }
            snapshot.commits = parseCommits(git(root, TIMEOUT_LOCAL, "log", "-n", "80",
                    "--date=short", "--format=%H%x1f%h%x1f%an%x1f%ad%x1f%s%x1e").output);
        }

        snapshot.status = parseStatus(git(root, TIMEOUT_LOCAL,
                "status", "--porcelain=v1", "-z", "--untracked-files=all").output);
        info.dirtyCount = snapshot.status.size();
        for (StatusItem item : snapshot.status) {
            if (item.staged()) info.stagedCount++;
            if (item.hasUnstaged() || item.untracked() || item.conflict()) info.unstagedCount++;
        }

        loadRemote(info, snapshot);
        loadIdentity(root, snapshot);

        // Default branch, offline first.
        TermuxShell.Result sym = git(root, TIMEOUT_LOCAL,
                "symbolic-ref", "--quiet", "--short", "refs/remotes/origin/HEAD");
        if (sym.ok()) {
            String value = sym.outputTrimmed();
            if (value.startsWith("origin/")) value = value.substring("origin/".length());
            if (!value.isEmpty()) info.defaultBranch = value;
        }
        return snapshot;
    }

    private static void loadRemote(RepoInfo info, RepoSnapshot snapshot) {
        TermuxShell.Result remotes = git(info.root, TIMEOUT_LOCAL, "remote");
        if (!remotes.ok()) return;
        List<String> names = new ArrayList<>();
        for (String line : remotes.output.split("\n")) {
            String name = line.trim();
            if (!name.isEmpty()) names.add(name);
        }
        if (names.isEmpty()) return;
        String chosen = names.contains("origin") ? "origin" : names.get(0);
        TermuxShell.Result url = git(info.root, TIMEOUT_LOCAL, "remote", "get-url", chosen);
        if (!url.ok()) return;
        info.remoteName = chosen;
        info.remoteUrl = url.outputTrimmed();
        info.repoSlug = parseGithubSlug(info.remoteUrl);
        if (info.repoSlug != null) {
            info.webUrl = "https://github.com/" + info.repoSlug;
        }
    }

    private static void loadIdentity(String root, RepoSnapshot snapshot) {
        TermuxShell.Result name = git(root, TIMEOUT_LOCAL, "config", "--get", "user.name");
        if (name.ok()) {
            String v = name.outputTrimmed();
            if (!v.isEmpty()) snapshot.userName = v;
        }
        TermuxShell.Result email = git(root, TIMEOUT_LOCAL, "config", "--get", "user.email");
        if (email.ok()) {
            String v = email.outputTrimmed();
            if (!v.isEmpty()) snapshot.userEmail = v;
        }
    }

    private static String field(String[] fields, int index) {
        return index < fields.length ? fields[index] : "";
    }

    static List<StatusItem> parseStatus(String output) {
        List<StatusItem> items = new ArrayList<>();
        if (output == null || output.isEmpty()) return items;
        String[] tokens = output.split("\u0000", -1);
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.isEmpty() || token.length() < 4) continue;
            char x = token.charAt(0);
            char y = token.charAt(1);
            if (x == '!' && y == '!') continue;
            StatusItem item = new StatusItem();
            item.x = x;
            item.y = y;
            item.path = token.substring(3);
            if (x == 'R' || x == 'C' || y == 'R' || y == 'C') {
                if (i + 1 < tokens.length && !tokens[i + 1].isEmpty()) {
                    item.origPath = tokens[i + 1];
                    i++;
                }
            }
            items.add(item);
        }
        return items;
    }

    static List<Commit> parseCommits(String output) {
        List<Commit> commits = new ArrayList<>();
        if (output == null || output.trim().isEmpty()) return commits;
        for (String record : output.split("\u001e")) {
            String trimmed = record.trim();
            if (trimmed.isEmpty()) continue;
            String[] fields = trimmed.split("\u001f", -1);
            if (fields.length < 5) continue;
            Commit commit = new Commit();
            commit.hash = fields[0];
            commit.shortHash = fields[1];
            commit.author = fields[2];
            commit.date = fields[3];
            commit.subject = fields[4];
            commits.add(commit);
        }
        return commits;
    }

    static String parseGithubSlug(String remoteUrl) {
        if (remoteUrl == null) return null;
        String value = remoteUrl.trim();
        if (value.startsWith("git@github.com:")) {
            value = value.substring("git@github.com:".length());
        } else if (value.startsWith("ssh://git@github.com/")) {
            value = value.substring("ssh://git@github.com/".length());
        } else if (value.startsWith("ssh://git@www.github.com/")) {
            value = value.substring("ssh://git@www.github.com/".length());
        } else if (value.startsWith("https://github.com/")) {
            value = value.substring("https://github.com/".length());
        } else if (value.startsWith("https://www.github.com/")) {
            value = value.substring("https://www.github.com/".length());
        } else if (value.startsWith("http://github.com/")) {
            value = value.substring("http://github.com/".length());
        } else if (value.startsWith("git://github.com/")) {
            value = value.substring("git://github.com/".length());
        } else {
            return null;
        }
        int query = value.indexOf('?');
        if (query >= 0) value = value.substring(0, query);
        while (value.startsWith("/")) value = value.substring(1);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (value.endsWith(".git")) value = value.substring(0, value.length() - 4);
        String[] parts = value.split("/");
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return null;
        return parts[0] + "/" + parts[1];
    }

    // ------------------------------------------------------------ auth

    static AuthInfo authInfo() {
        TermuxShell.Result result = gh(TermuxShell.TERMUX_HOME, 25, "auth", "status");
        AuthInfo info = new AuthInfo();
        info.output = result.output;
        String cleaned = ANSI.matcher(result.output).replaceAll("");
        Matcher matcher = Pattern.compile("account\\s+([A-Za-z0-9_.-]+)").matcher(cleaned);
        if (matcher.find()) {
            info.account = matcher.group(1);
        }
        info.loggedIn = result.ok() && cleaned.contains("Logged in");
        if (!info.loggedIn) {
            // Some gh versions exit non-zero when one of several hosts is invalid.
            info.loggedIn = cleaned.contains("Logged in to") && info.account != null;
        }
        return info;
    }

    // ------------------------------------------------------------ changes

    static TermuxShell.Result stage(String root, StatusItem item) {
        return git(root, TIMEOUT_LOCAL, "add", "-A", "--", item.path);
    }

    static TermuxShell.Result stageAll(String root) {
        return git(root, TIMEOUT_LOCAL, "add", "-A");
    }

    static TermuxShell.Result unstage(String root, StatusItem item) {
        TermuxShell.Result result = git(root, TIMEOUT_LOCAL, "reset", "-q", "HEAD", "--", item.path);
        if (!result.ok()) {
            result = git(root, TIMEOUT_LOCAL, "rm", "--cached", "-r", "-q", "--", item.path);
        }
        return result;
    }

    static TermuxShell.Result unstageAll(String root) {
        TermuxShell.Result result = git(root, TIMEOUT_LOCAL, "reset", "-q", "HEAD");
        if (!result.ok()) {
            result = git(root, TIMEOUT_LOCAL, "rm", "--cached", "-r", "-q", ".");
        }
        return result;
    }

    static TermuxShell.Result discard(String root, StatusItem item, boolean hasHead) {
        if (item.untracked()) {
            File file = safeChild(root, item.path);
            if (file == null) return new TermuxShell.Result(1, "Refusing to delete outside the repository.", false);
            try {
                deleteRecursively(file);
                return new TermuxShell.Result(0, "", false);
            } catch (IOException e) {
                return new TermuxShell.Result(1, e.getMessage() == null ? e.toString() : e.getMessage(), false);
            }
        }
        if (!hasHead) {
            TermuxShell.Result rm = git(root, TIMEOUT_LOCAL, "rm", "--cached", "-r", "-q", "--", item.path);
            File file = safeChild(root, item.path);
            if (rm.ok() && file != null && file.exists()) {
                try {
                    deleteRecursively(file);
                } catch (IOException ignored) {
                    // The index entry is already removed.
                }
            }
            return rm;
        }
        TermuxShell.Result restore = git(root, TIMEOUT_LOCAL,
                "restore", "--staged", "--worktree", "--", item.path);
        if (restore.ok()) return restore;
        TermuxShell.Result checkout = git(root, TIMEOUT_LOCAL, "checkout", "--", item.path);
        if (checkout.ok()) return checkout;
        return restore;
    }

    private static File safeChild(String root, String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) return null;
        File rootFile = new File(root);
        File child = new File(rootFile, relativePath);
        try {
            String rootCanonical = rootFile.getCanonicalPath();
            String childCanonical = child.getCanonicalPath();
            if (childCanonical.equals(rootCanonical)
                    || !childCanonical.startsWith(rootCanonical + File.separator)) {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
        return child;
    }

    private static void deleteRecursively(File file) throws IOException {
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        if (!file.delete() && file.exists()) {
            throw new IOException("Could not delete " + file.getAbsolutePath());
        }
    }

    static String previewUntracked(String root, String path) {
        File file = new File(root, path);
        if (!file.isFile()) return "File does not exist on disk.";
        if (file.length() > MAX_UNTRACKED_PREVIEW) {
            return "File is too large to preview (" + file.length() + " bytes).";
        }
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] bytes = readAll(in, MAX_UNTRACKED_PREVIEW);
            for (int i = 0; i < Math.min(bytes.length, 8192); i++) {
                if (bytes[i] == 0) return "Binary file — no text preview.";
            }
            String text = decodeUtf8Strict(bytes);
            if (text == null) return "Binary or non-UTF-8 file — no text preview.";
            if (text.isEmpty()) return "Empty file.";
            StringBuilder out = new StringBuilder();
            out.append("diff --git a/").append(path).append(" b/").append(path).append('\n');
            out.append("new file\n--- /dev/null\n+++ b/").append(path).append('\n');
            String[] lines = text.split("\n", -1);
            int lineCount = lines.length;
            if (lines.length > 0 && lines[lines.length - 1].isEmpty()) lineCount--;
            out.append("@@ -0,0 +1,").append(lineCount).append(" @@\n");
            for (int i = 0; i < lineCount; i++) {
                out.append('+').append(lines[i]).append('\n');
            }
            return out.toString();
        } catch (IOException e) {
            return "Could not read file: " + e.getMessage();
        }
    }

    static String fileDiff(String root, StatusItem item, boolean staged) {
        String path = item.path;
        if (!staged && item.untracked()) {
            return previewUntracked(root, path);
        }
        List<String> args = new ArrayList<>();
        args.add("diff");
        args.add("--no-color");
        args.add("--no-ext-diff");
        args.add("--find-renames");
        if (staged) args.add("--cached");
        args.add("--");
        args.add(path);
        TermuxShell.Result result = git(root, TIMEOUT_LOCAL, args.toArray(new String[0]));
        String out = result.output;
        if (!result.ok() && out.trim().isEmpty()) {
            return "Could not load diff:\n" + result.failureText();
        }
        if (out.trim().isEmpty()) {
            if (staged) return "No staged text changes for this file.";
            if (item.hasUnstaged() && item.conflict()) {
                return "This file has merge conflicts. Resolve the conflict and stage the file.";
            }
            return "No unstaged text changes for this file.";
        }
        return out;
    }

    static String commitDiff(String root, String hash, String path) {
        List<String> args = new ArrayList<>();
        args.add("show");
        args.add("--no-color");
        args.add("--no-ext-diff");
        args.add("--format=fuller");
        args.add("--stat");
        args.add("--patch");
        args.add(hash);
        if (path != null && !path.isEmpty()) {
            args.add("--");
            args.add(path);
        }
        TermuxShell.Result result = git(root, TIMEOUT_LOCAL, args.toArray(new String[0]));
        if (!result.ok() && result.output.trim().isEmpty()) {
            return "Could not load commit:\n" + result.failureText();
        }
        return result.output;
    }

    // ------------------------------------------------------------ commit / sync / branches

    static TermuxShell.Result getIdentityValue(String root, String key) {
        return git(root, TIMEOUT_LOCAL, "config", "--get", key);
    }

    static TermuxShell.Result setIdentity(String root, String name, String email) {
        TermuxShell.Result r = git(root, TIMEOUT_LOCAL, "config", "user.name", name);
        if (!r.ok()) return r;
        return git(root, TIMEOUT_LOCAL, "config", "user.email", email);
    }

    static TermuxShell.Result commit(String root, String message) {
        return git(root, TIMEOUT_LOCAL, "commit", "-m", message);
    }

    static TermuxShell.Result fetch(String root) {
        return git(root, TIMEOUT_NETWORK, "fetch", "--all", "--prune");
    }

    static TermuxShell.Result pull(String root) {
        return git(root, TIMEOUT_NETWORK, "pull", "--ff-only");
    }

    static TermuxShell.Result push(String root, boolean hasUpstream, String branch) {
        if (hasUpstream) {
            return git(root, TIMEOUT_NETWORK, "push");
        }
        return git(root, TIMEOUT_NETWORK, "push", "-u", "origin", branch);
    }

    static List<Branch> branches(String root) {
        List<Branch> result = new ArrayList<>();
        List<String> localNames = new ArrayList<>();
        TermuxShell.Result local = git(root, TIMEOUT_LOCAL, "branch",
                "--format=%(refname:short)%00%(HEAD)%00%(upstream:short)%1e");
        if (local.ok()) {
            for (String record : local.output.split("\u001e")) {
                String trimmed = record.trim();
                if (trimmed.isEmpty()) continue;
                String[] fields = trimmed.split("\u0000", -1);
                if (fields.length < 3 || fields[0].isEmpty()) continue;
                Branch branch = new Branch();
                branch.name = fields[0];
                branch.current = "*".equals(fields[1].trim());
                branch.upstream = fields[2];
                branch.remote = false;
                result.add(branch);
                localNames.add(branch.name);
            }
        }
        TermuxShell.Result remote = git(root, TIMEOUT_LOCAL, "branch", "--remotes",
                "--format=%(refname:short)%1e");
        if (remote.ok()) {
            for (String record : remote.output.split("\u001e")) {
                String name = record.trim();
                if (name.isEmpty() || name.endsWith("/HEAD")) continue;
                String localCandidate = name;
                int slash = name.indexOf('/');
                if (slash > 0) localCandidate = name.substring(slash + 1);
                if (localNames.contains(localCandidate)) continue;
                Branch branch = new Branch();
                branch.name = name;
                branch.remote = true;
                branch.current = false;
                result.add(branch);
            }
        }
        return result;
    }

    static TermuxShell.Result checkoutBranch(String root, Branch branch) {
        if (!branch.remote) {
            return git(root, TIMEOUT_NETWORK, "checkout", branch.name);
        }
        String localName = branch.name;
        int slash = branch.name.indexOf('/');
        if (slash > 0) localName = branch.name.substring(slash + 1);
        TermuxShell.Result existing = git(root, TIMEOUT_LOCAL, "show-ref", "--verify", "--quiet",
                "refs/heads/" + localName);
        if (existing.ok()) {
            return git(root, TIMEOUT_NETWORK, "checkout", localName);
        }
        return git(root, TIMEOUT_NETWORK, "checkout", "--track", branch.name);
    }

    static TermuxShell.Result createBranch(String root, String name) {
        String branch = name == null ? "" : name.trim();
        if (branch.isEmpty()) return new TermuxShell.Result(1, "Branch name cannot be empty.", false);
        TermuxShell.Result valid = git(root, TIMEOUT_LOCAL, "check-ref-format", "--branch", branch);
        if (!valid.ok()) return valid;
        return git(root, TIMEOUT_NETWORK, "checkout", "-b", branch);
    }

    static String defaultBranch(String root) {
        TermuxShell.Result sym = git(root, TIMEOUT_LOCAL,
                "symbolic-ref", "--quiet", "--short", "refs/remotes/origin/HEAD");
        if (sym.ok()) {
            String value = sym.outputTrimmed();
            if (value.startsWith("origin/")) value = value.substring("origin/".length());
            if (!value.isEmpty()) return value;
        }
        TermuxShell.Result view = gh(root, 25, "repo", "view",
                "--json", "defaultBranchRef", "--jq", ".defaultBranchRef.name");
        if (view.ok()) {
            String value = view.outputTrimmed();
            if (!value.isEmpty()) return value;
        }
        return "main";
    }

    // ------------------------------------------------------------ GitHub tab

    static List<PrItem> listPrs(String root) throws IOException {
        TermuxShell.Result result = gh(root, TIMEOUT_GH, "pr", "list",
                "--state", "open", "--limit", "30",
                "--json", "number,title,author,headRefName,isDraft,updatedAt,url,reviewDecision");
        if (!result.ok()) throw new IOException(result.failureText());
        List<PrItem> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(result.output);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.getJSONObject(i);
                PrItem item = new PrItem();
                item.number = object.optInt("number");
                item.title = object.optString("title", "");
                JSONObject author = object.optJSONObject("author");
                item.author = author == null ? "ghost" : author.optString("login", "ghost");
                item.headRef = object.optString("headRefName", "");
                item.draft = object.optBoolean("isDraft", false);
                item.updatedAt = shortDate(object.optString("updatedAt", ""));
                item.reviewDecision = object.isNull("reviewDecision")
                        ? "" : object.optString("reviewDecision", "");
                item.url = object.optString("url", "");
                items.add(item);
            }
        } catch (Exception e) {
            throw new IOException("Could not parse gh pr list output: " + e.getMessage());
        }
        return items;
    }

    static List<IssueItem> listIssues(String root) throws IOException {
        TermuxShell.Result result = gh(root, TIMEOUT_GH, "issue", "list",
                "--state", "open", "--limit", "30",
                "--json", "number,title,author,labels,updatedAt,url");
        if (!result.ok()) throw new IOException(result.failureText());
        List<IssueItem> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(result.output);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.getJSONObject(i);
                IssueItem item = new IssueItem();
                item.number = object.optInt("number");
                item.title = object.optString("title", "");
                JSONObject author = object.optJSONObject("author");
                item.author = author == null ? "ghost" : author.optString("login", "ghost");
                JSONArray labels = object.optJSONArray("labels");
                List<String> names = new ArrayList<>();
                if (labels != null) {
                    for (int j = 0; j < labels.length(); j++) {
                        JSONObject label = labels.optJSONObject(j);
                        if (label != null) {
                            String name = label.optString("name", "");
                            if (!name.isEmpty()) names.add(name);
                        }
                    }
                }
                item.labels = android.text.TextUtils.join(" · ", names);
                item.updatedAt = shortDate(object.optString("updatedAt", ""));
                item.url = object.optString("url", "");
                items.add(item);
            }
        } catch (Exception e) {
            throw new IOException("Could not parse gh issue list output: " + e.getMessage());
        }
        return items;
    }

    static TermuxShell.Result checkoutPr(String root, int number) {
        return gh(root, TIMEOUT_NETWORK, "pr", "checkout", String.valueOf(number));
    }

    static TermuxShell.Result createPr(String root, String base, String head,
                                       String title, String body) {
        return gh(root, TIMEOUT_GH, "pr", "create",
                "--base", base, "--head", head, "--title", title, "--body", body == null ? "" : body);
    }

    private static String shortDate(String iso) {
        if (iso == null) return "";
        if (iso.length() >= 10) return iso.substring(0, 10);
        return iso;
    }

    // ------------------------------------------------------------ releases

    static List<ReleaseItem> listReleases(String root, String slug) throws IOException {
        if (slug == null || slug.trim().isEmpty()) {
            throw new IOException("No GitHub repository is configured.");
        }
        TermuxShell.Result result = gh(root, TIMEOUT_GH,
                "api", "repos/" + slug.trim() + "/releases?per_page=30");
        if (!result.ok()) throw new IOException(result.failureText());
        List<ReleaseItem> items = new ArrayList<>();
        try {
            String raw = result.outputTrimmed();
            int start = raw.indexOf('[');
            if (start > 0) raw = raw.substring(start);
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                ReleaseItem item = new ReleaseItem();
                item.tagName = object.optString("tag_name", "");
                item.name = object.optString("name", "");
                item.draft = object.optBoolean("draft", false);
                item.prerelease = object.optBoolean("prerelease", false);
                item.createdAt = shortDate(object.optString("created_at", ""));
                item.publishedAt = shortDate(object.optString("published_at", ""));
                item.url = object.optString("html_url", "");
                item.targetCommitish = object.optString("target_commitish", "");
                item.body = object.optString("body", "");
                JSONObject author = object.optJSONObject("author");
                item.author = author == null ? "" : author.optString("login", "");
                JSONArray assets = object.optJSONArray("assets");
                if (assets != null) {
                    for (int j = 0; j < assets.length(); j++) {
                        JSONObject assetObject = assets.optJSONObject(j);
                        if (assetObject == null) continue;
                        ReleaseAsset asset = new ReleaseAsset();
                        asset.name = assetObject.optString("name", "");
                        asset.size = assetObject.optLong("size", 0L);
                        asset.downloads = assetObject.optInt("download_count", 0);
                        asset.url = assetObject.optString("browser_download_url", "");
                        item.assets.add(asset);
                    }
                }
                if (item.url.isEmpty() && !item.tagName.isEmpty()) {
                    item.url = "https://github.com/" + slug.trim() + "/releases/tag/" + item.tagName;
                }
                items.add(item);
            }
        } catch (Exception e) {
            throw new IOException("Could not parse releases output: " + e.getMessage());
        }
        return items;
    }

    static TermuxShell.Result createRelease(String root, String tag, String title, String notes,
                                            String target, boolean draft, boolean prerelease,
                                            List<String> files) {
        String cleanTag = tag == null ? "" : tag.trim();
        if (cleanTag.isEmpty()) {
            return new TermuxShell.Result(1, "Release tag cannot be empty.", false);
        }
        if (cleanTag.startsWith("-") || cleanTag.contains("\n") || cleanTag.contains("\r")) {
            return new TermuxShell.Result(1, "Invalid release tag: " + cleanTag, false);
        }
        List<String> args = new ArrayList<>();
        args.add("release");
        args.add("create");
        args.add(cleanTag);
        String cleanTitle = title == null ? "" : title.trim();
        if (!cleanTitle.isEmpty()) {
            args.add("--title");
            args.add(cleanTitle);
        }
        args.add("--notes");
        args.add(notes == null ? "" : notes);
        if (draft) args.add("--draft");
        if (prerelease) args.add("--prerelease");
        String cleanTarget = target == null ? "" : target.trim();
        if (!cleanTarget.isEmpty()) {
            if (cleanTarget.startsWith("-") || cleanTarget.contains("\n") || cleanTarget.contains("\r")) {
                return new TermuxShell.Result(1, "Invalid target branch or commit.", false);
            }
            args.add("--target");
            args.add(cleanTarget);
        }
        TermuxShell.Result fileError = appendReleaseFiles(args, files);
        if (fileError != null) return fileError;
        return gh(root, TIMEOUT_UPLOAD, args.toArray(new String[0]));
    }

    static TermuxShell.Result uploadReleaseAssets(String root, String tag, List<String> files,
                                                   boolean clobber) {
        String cleanTag = tag == null ? "" : tag.trim();
        if (cleanTag.isEmpty() || cleanTag.startsWith("-")) {
            return new TermuxShell.Result(1, "Invalid release tag.", false);
        }
        if (files == null || files.isEmpty()) {
            return new TermuxShell.Result(1, "Select at least one file to upload.", false);
        }
        List<String> args = new ArrayList<>();
        args.add("release");
        args.add("upload");
        args.add(cleanTag);
        if (clobber) args.add("--clobber");
        TermuxShell.Result fileError = appendReleaseFiles(args, files);
        if (fileError != null) return fileError;
        return gh(root, TIMEOUT_UPLOAD, args.toArray(new String[0]));
    }

    private static TermuxShell.Result appendReleaseFiles(List<String> args, List<String> files) {
        if (files == null) return null;
        for (String path : files) {
            if (path == null || path.trim().isEmpty()) continue;
            File file = new File(path);
            if (!file.isFile()) {
                return new TermuxShell.Result(1, "Release file not found: " + path, false);
            }
            args.add(file.getAbsolutePath());
        }
        return null;
    }

    // ------------------------------------------------------------ text files

    static String decodeUtf8Strict(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    static byte[] readAll(FileInputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1 && out.size() < maxBytes) {
            int allowed = Math.min(read, maxBytes - out.size());
            out.write(buffer, 0, allowed);
        }
        return out.toByteArray();
    }
}
