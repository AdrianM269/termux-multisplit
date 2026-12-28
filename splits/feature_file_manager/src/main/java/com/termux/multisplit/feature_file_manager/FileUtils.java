package com.termux.multisplit.feature_file_manager;

import android.os.StatFs;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.webkit.MimeTypeMap;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Filesystem helpers for the Termux File Manager split. */
final class FileUtils {
    static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    static final String TERMUX_PREFIX = "/data/data/com.termux/files/usr";
    static final String EXTERNAL_STORAGE = "/storage/emulated/0";

    static final int SORT_NAME = 0;
    static final int SORT_SIZE = 1;
    static final int SORT_DATE = 2;
    static final int SORT_TYPE = 3;

    static final int ARCHIVE_NONE = 0;
    static final int ARCHIVE_ZIP = 1;
    static final int ARCHIVE_TAR = 2;

    private static final int COPY_BUFFER = 64 * 1024;
    private static final int EOF = -1;

    interface ProgressListener {
        void onProgress(String message);
    }

    static final ProgressListener NO_PROGRESS = message -> { };

    static final class CancelledException extends Exception {
        CancelledException() {
            super("Cancelled");
        }
    }

    private FileUtils() {
    }

    static void checkCancel(AtomicBoolean cancel) throws CancelledException {
        if (cancel != null && cancel.get()) {
            throw new CancelledException();
        }
    }

    static boolean isSymlink(File file) {
        if (file == null) {
            return false;
        }
        try {
            StructStat stat = Os.lstat(file.getAbsolutePath());
            return OsConstants.S_ISLNK(stat.st_mode);
        } catch (Exception ignored) {
            return false;
        }
    }

    static String readLink(File file) {
        try {
            return Os.readlink(file.getAbsolutePath());
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean isDirectoryNoFollow(File file) {
        if (file == null) {
            return false;
        }
        if (isSymlink(file)) {
            String target = readLink(file);
            if (target == null) {
                return false;
            }
            File resolved = target.startsWith("/") ? new File(target) : new File(file.getParentFile(), target);
            return resolved.isDirectory();
        }
        return file.isDirectory();
    }

    static String formatSize(long bytes) {
        if (bytes < 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024d && unit < units.length - 1) {
            value /= 1024d;
            unit++;
        }
        if (value >= 100d) {
            return String.format(Locale.US, "%.0f %s", value, units[unit]);
        }
        return String.format(Locale.US, "%.1f %s", value, units[unit]);
    }

    static String formatDate(long millis) {
        if (millis <= 0) {
            return "—";
        }
        return new SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.US).format(new Date(millis));
    }

    static String mimeType(File file) {
        if (file == null) {
            return "application/octet-stream";
        }
        if (file.isDirectory()) {
            return "inode/directory";
        }
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (name.endsWith(".zip")) return "application/zip";
        if (name.endsWith(".tar")) return "application/x-tar";
        if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) return "application/gzip";
        if (name.endsWith(".tar.bz2") || name.endsWith(".tbz2")) return "application/x-bzip2";
        if (name.endsWith(".tar.xz") || name.endsWith(".txz")) return "application/x-xz";
        if (name.endsWith(".md")) return "text/markdown";
        if (name.endsWith(".json")) return "application/json";
        if (name.endsWith(".xml")) return "text/xml";
        if (name.endsWith(".html") || name.endsWith(".htm")) return "text/html";
        if (name.endsWith(".css")) return "text/css";
        if (name.endsWith(".js")) return "application/javascript";
        if (name.endsWith(".sh") || name.endsWith(".bash") || name.endsWith(".zsh")) return "text/x-shellscript";
        if (name.endsWith(".py")) return "text/x-python";
        if (name.endsWith(".java")) return "text/x-java-source";
        if (name.endsWith(".kt")) return "text/x-kotlin";
        if (name.endsWith(".c") || name.endsWith(".h")) return "text/x-c";
        if (name.endsWith(".cpp") || name.endsWith(".cc") || name.endsWith(".hpp")) return "text/x-c++";
        if (name.endsWith(".pdf")) return "application/pdf";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".gif")) return "image/gif";
        if (name.endsWith(".webp")) return "image/webp";
        if (name.endsWith(".bmp")) return "image/bmp";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".mp3")) return "audio/mpeg";
        if (name.endsWith(".wav")) return "audio/wav";
        if (name.endsWith(".ogg") || name.endsWith(".opus")) return "audio/ogg";
        if (name.endsWith(".flac")) return "audio/flac";
        if (name.endsWith(".m4a")) return "audio/mp4";
        if (name.endsWith(".mp4")) return "video/mp4";
        if (name.endsWith(".mkv")) return "video/x-matroska";
        if (name.endsWith(".webm")) return "video/webm";
        if (name.endsWith(".avi")) return "video/x-msvideo";
        if (name.endsWith(".mov")) return "video/quicktime";
        if (name.endsWith(".txt") || name.endsWith(".log") || name.endsWith(".ini")
                || name.endsWith(".conf") || name.endsWith(".cfg") || name.endsWith(".csv")
                || name.endsWith(".properties") || name.endsWith(".gradle") || name.endsWith(".toml")
                || name.endsWith(".yml") || name.endsWith(".yaml")) return "text/plain";
        String ext = extensionOf(name);
        if (!ext.isEmpty()) {
            String mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mapped != null) {
                return mapped;
            }
        }
        return "application/octet-stream";
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1);
    }

    static boolean isImageFile(File file) {
        if (file == null || file.isDirectory()) return false;
        String mime = mimeType(file);
        return mime.startsWith("image/") && !mime.equals("image/svg+xml");
    }

    static boolean isTextFile(File file) {
        if (file == null || file.isDirectory()) return false;
        String name = file.getName().toLowerCase(Locale.US);
        if (name.equals(".bashrc") || name.equals(".profile") || name.equals(".bash_profile")
                || name.equals(".zshrc") || name.equals(".gitignore") || name.equals(".gitconfig")
                || name.equals("makefile") || name.equals("dockerfile") || name.equals("license")) {
            return true;
        }
        String mime = mimeType(file);
        if (mime.startsWith("text/") || mime.equals("application/json")
                || mime.equals("application/javascript") || mime.equals("application/xml")) {
            return true;
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            String ext = name.substring(dot + 1);
            switch (ext) {
                case "kt":
                case "kts":
                case "gradle":
                case "properties":
                case "toml":
                case "ts":
                case "tsx":
                case "jsx":
                case "mjs":
                case "cjs":
                case "rs":
                case "go":
                case "rb":
                case "php":
                case "lua":
                case "pl":
                case "swift":
                case "cs":
                case "sql":
                case "vue":
                case "svelte":
                case "env":
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    static boolean looksBinary(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[Math.min(4096, (int) Math.max(1, file.length()))];
            int read = in.read(buf);
            for (int i = 0; i < read; i++) {
                if (buf[i] == 0) {
                    return true;
                }
            }
            return false;
        } catch (IOException ignored) {
            return false;
        }
    }

    static int archiveType(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".zip")) return ARCHIVE_ZIP;
        if (lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz")
                || lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2")
                || lower.endsWith(".tar.xz") || lower.endsWith(".txz")) {
            return ARCHIVE_TAR;
        }
        return ARCHIVE_NONE;
    }

    static String archiveBaseName(String name) {
        String lower = name.toLowerCase(Locale.US);
        String[] suffixes = {".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".tar"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix) && name.length() > suffix.length()) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return name;
    }

    static Comparator<File> comparator(int mode, boolean ascending) {
        return (a, b) -> {
            boolean aDir = a.isDirectory();
            boolean bDir = b.isDirectory();
            if (aDir != bDir) {
                return aDir ? -1 : 1;
            }
            int cmp;
            switch (mode) {
                case SORT_SIZE:
                    cmp = Long.compare(a.length(), b.length());
                    break;
                case SORT_DATE:
                    cmp = Long.compare(a.lastModified(), b.lastModified());
                    break;
                case SORT_TYPE:
                    String ea = extensionOf(a.getName().toLowerCase(Locale.US));
                    String eb = extensionOf(b.getName().toLowerCase(Locale.US));
                    cmp = ea.compareToIgnoreCase(eb);
                    break;
                case SORT_NAME:
                default:
                    cmp = a.getName().compareToIgnoreCase(b.getName());
                    break;
            }
            if (cmp == 0) {
                cmp = a.getName().compareToIgnoreCase(b.getName());
            }
            return ascending ? cmp : -cmp;
        };
    }

    static String sortLabel(int mode, boolean asc) {
        String name;
        switch (mode) {
            case SORT_SIZE:
                name = "Size";
                break;
            case SORT_DATE:
                name = "Date modified";
                break;
            case SORT_TYPE:
                name = "Type";
                break;
            case SORT_NAME:
            default:
                name = "Name";
                break;
        }
        return name + (asc ? " (ascending)" : " (descending)");
    }

    static long treeSize(File file) {
        if (file == null) return 0;
        if (isSymlink(file)) return 0;
        if (file.isFile()) return file.length();
        File[] kids = file.listFiles();
        if (kids == null) return 0;
        long total = 0;
        for (File kid : kids) {
            if (!isSymlink(kid)) {
                total += treeSize(kid);
            }
        }
        return total;
    }

    static int chmod(File file, int mode) {
        try {
            Os.chmod(file.getAbsolutePath(), mode);
            return 0;
        } catch (Exception e) {
            boolean ok = true;
            if ((mode & 0400) != 0) ok &= file.setReadable(true, true);
            if ((mode & 0200) != 0) ok &= file.setWritable(true, true);
            if ((mode & 0100) != 0) ok &= file.setExecutable(true, true);
            return ok ? 0 : -1;
        }
    }

    static String permissionOctal(File file) {
        try {
            StructStat stat = Os.lstat(file.getAbsolutePath());
            return String.format(Locale.US, "%04o", stat.st_mode & 07777);
        } catch (Exception e) {
            return "0644";
        }
    }

    static String permissionString(File file) {
        try {
            StructStat stat = Os.lstat(file.getAbsolutePath());
            int mode = stat.st_mode;
            StringBuilder sb = new StringBuilder();
            if (OsConstants.S_ISDIR(mode)) sb.append('d');
            else if (OsConstants.S_ISLNK(mode)) sb.append('l');
            else if (OsConstants.S_ISREG(mode)) sb.append('-');
            else sb.append('?');
            sb.append((mode & 0400) != 0 ? 'r' : '-');
            sb.append((mode & 0200) != 0 ? 'w' : '-');
            if ((mode & 04000) != 0) sb.append((mode & 0100) != 0 ? 's' : 'S');
            else sb.append((mode & 0100) != 0 ? 'x' : '-');
            sb.append((mode & 0040) != 0 ? 'r' : '-');
            sb.append((mode & 0020) != 0 ? 'w' : '-');
            if ((mode & 02000) != 0) sb.append((mode & 0010) != 0 ? 's' : 'S');
            else sb.append((mode & 0010) != 0 ? 'x' : '-');
            sb.append((mode & 0004) != 0 ? 'r' : '-');
            sb.append((mode & 0002) != 0 ? 'w' : '-');
            if ((mode & 01000) != 0) sb.append((mode & 0001) != 0 ? 't' : 'T');
            else sb.append((mode & 0001) != 0 ? 'x' : '-');
            return sb.toString();
        } catch (Exception e) {
            return "----------";
        }
    }

    static String storageSummary(File dir) {
        try {
            StatFs stat = new StatFs(dir.getAbsolutePath());
            long free = stat.getAvailableBytes();
            long total = stat.getTotalBytes();
            return formatSize(free) + " free of " + formatSize(total);
        } catch (Exception e) {
            return "";
        }
    }

    static void deleteRecursive(File target, ProgressListener progress, AtomicBoolean cancel)
            throws IOException, CancelledException {
        checkCancel(cancel);
        if (target == null) return;
        if (!target.exists() && !isSymlink(target)) {
            return;
        }
        if (isSymlink(target)) {
            if (!target.delete() && (target.exists() || isSymlink(target))) {
                throw new IOException("Cannot delete link " + target.getAbsolutePath());
            }
            progress.onProgress("Deleted " + target.getName());
            return;
        }
        if (target.isDirectory()) {
            File[] kids = target.listFiles();
            if (kids != null) {
                for (File kid : kids) {
                    checkCancel(cancel);
                    deleteRecursive(kid, progress, cancel);
                }
            }
            if (!target.delete()) {
                throw new IOException("Cannot delete folder " + target.getAbsolutePath());
            }
            progress.onProgress("Deleted " + target.getName());
            return;
        }
        if (!target.delete()) {
            throw new IOException("Cannot delete " + target.getAbsolutePath());
        }
        progress.onProgress("Deleted " + target.getName());
    }

    static void copyRecursive(File src, File dst, ProgressListener progress, AtomicBoolean cancel)
            throws IOException, CancelledException {
        checkCancel(cancel);
        if (src.getCanonicalPath().equals(dst.getCanonicalPath())) {
            throw new IOException("Source and destination are the same");
        }
        if (dst.exists() || isSymlink(dst)) {
            deleteRecursive(dst, NO_PROGRESS, cancel);
        }
        if (isSymlink(src)) {
            String target = readLink(src);
            if (target != null) {
                File parent = dst.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("Cannot create folder " + parent.getAbsolutePath());
                }
                try {
                    Os.symlink(target, dst.getAbsolutePath());
                    progress.onProgress("Copied link " + src.getName());
                    return;
                } catch (Exception e) {
                    if (src.isDirectory()) {
                        throw new IOException("Cannot copy folder link " + src.getAbsolutePath());
                    }
                }
            }
        }
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw new IOException("Cannot create folder " + dst.getAbsolutePath());
            }
            copyPermissions(src, dst);
            File[] kids = src.listFiles();
            if (kids != null) {
                for (File kid : kids) {
                    checkCancel(cancel);
                    copyRecursive(kid, new File(dst, kid.getName()), progress, cancel);
                }
            }
            dst.setLastModified(src.lastModified());
            progress.onProgress("Copied folder " + src.getName());
            return;
        }
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create folder " + parent.getAbsolutePath());
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(src));
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst))) {
            byte[] buffer = new byte[COPY_BUFFER];
            int read;
            int loops = 0;
            while ((read = in.read(buffer)) != EOF) {
                out.write(buffer, 0, read);
                if ((++loops & 0x3F) == 0) {
                    checkCancel(cancel);
                }
            }
        } catch (IOException | CancelledException e) {
            // Remove the partial copy on failure.
            dst.delete();
            throw e;
        }
        copyPermissions(src, dst);
        dst.setLastModified(src.lastModified());
        progress.onProgress("Copied " + src.getName());
    }

    private static void copyPermissions(File src, File dst) {
        try {
            StructStat stat = Os.lstat(src.getAbsolutePath());
            Os.chmod(dst.getAbsolutePath(), stat.st_mode & 07777);
        } catch (Exception ignored) {
        }
    }

    static void moveRecursive(File src, File dst, ProgressListener progress, AtomicBoolean cancel)
            throws IOException, CancelledException {
        checkCancel(cancel);
        if (src.getCanonicalPath().equals(dst.getCanonicalPath())) {
            return;
        }
        if (src.isDirectory() && !isSymlink(src) && isInside(dst, src)) {
            throw new IOException("Cannot move a folder into itself");
        }
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create folder " + parent.getAbsolutePath());
        }
        if (dst.exists() || isSymlink(dst)) {
            deleteRecursive(dst, NO_PROGRESS, cancel);
        }
        if (src.renameTo(dst)) {
            progress.onProgress("Moved " + src.getName());
            return;
        }
        copyRecursive(src, dst, progress, cancel);
        deleteRecursive(src, NO_PROGRESS, cancel);
        progress.onProgress("Moved " + src.getName());
    }

    static boolean isInside(File child, File parent) {
        try {
            String childPath = child.getCanonicalPath();
            String parentPath = parent.getCanonicalPath();
            return childPath.equals(parentPath)
                    || childPath.startsWith(parentPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean pathExists(File file) {
        return file.exists() || isSymlink(file);
    }

    static File uniqueFile(File dir, String name) {
        return uniqueFile(dir, name, false);
    }

    static File uniqueFile(File dir, String name, boolean directory) {
        File candidate = new File(dir, name);
        if (!pathExists(candidate)) {
            return candidate;
        }
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (!directory && dot > 0 && dot < name.length() - 1) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int index = 1; index < 100000; index++) {
            File next = new File(dir, base + " (" + index + ")" + ext);
            if (!pathExists(next)) {
                return next;
            }
        }
        return new File(dir, base + " (" + System.currentTimeMillis() + ")" + ext);
    }

    static void zip(List<File> sources, File outZip, ProgressListener progress, AtomicBoolean cancel)
            throws IOException, CancelledException {
        File parent = outZip.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create folder " + parent.getAbsolutePath());
        }
        boolean completed = false;
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(outZip)))) {
            Set<String> usedRoots = new HashSet<>();
            for (File source : sources) {
                checkCancel(cancel);
                if (!pathExists(source)) {
                    throw new IOException("Missing source " + source.getAbsolutePath());
                }
                String rootName = source.getName();
                if (usedRoots.contains(rootName)) {
                    int index = 1;
                    while (usedRoots.contains(rootName + " (" + index + ")")) {
                        index++;
                    }
                    rootName = rootName + " (" + index + ")";
                }
                usedRoots.add(rootName);
                addZipEntry(zos, source, rootName, progress, cancel);
            }
            completed = true;
        } catch (IOException | CancelledException e) {
            outZip.delete();
            throw e;
        } finally {
            if (!completed) {
                outZip.delete();
            }
        }
        progress.onProgress("Created " + outZip.getName());
    }

    private static void addZipEntry(ZipOutputStream zos, File file, String entryName,
                                    ProgressListener progress, AtomicBoolean cancel)
            throws IOException, CancelledException {
        checkCancel(cancel);
        if (isSymlink(file)) {
            if (file.isDirectory()) {
                // Do not follow directory symlinks: they can create loops in Termux prefixes.
                return;
            }
        }
        if (file.isDirectory()) {
            String dirName = entryName.endsWith("/") ? entryName : entryName + "/";
            if (!entryName.isEmpty()) {
                ZipEntry entry = new ZipEntry(dirName);
                entry.setTime(file.lastModified());
                zos.putNextEntry(entry);
                zos.closeEntry();
            }
            File[] kids = file.listFiles();
            if (kids != null) {
                for (File kid : kids) {
                    addZipEntry(zos, kid, dirName + kid.getName(), progress, cancel);
                }
            }
            return;
        }
        ZipEntry entry = new ZipEntry(entryName);
        entry.setTime(file.lastModified());
        zos.putNextEntry(entry);
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[COPY_BUFFER];
            int read;
            while ((read = in.read(buffer)) != EOF) {
                zos.write(buffer, 0, read);
                checkCancel(cancel);
            }
        }
        zos.closeEntry();
        progress.onProgress("Adding " + entryName);
    }

    static void extractZip(File zip, File destDir, ProgressListener progress, AtomicBoolean cancel)
            throws IOException, CancelledException {
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Cannot create folder " + destDir.getAbsolutePath());
        }
        String destRoot = destDir.getCanonicalPath();
        boolean extractedAny = false;
        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry entry;
            byte[] buffer = new byte[COPY_BUFFER];
            while ((entry = zis.getNextEntry()) != null) {
                checkCancel(cancel);
                String name = entry.getName();
                File out = new File(destDir, name);
                String outPath = out.getCanonicalPath();
                if (!outPath.equals(destRoot) && !outPath.startsWith(destRoot + File.separator)) {
                    throw new IOException("Unsafe archive entry: " + name);
                }
                if (entry.isDirectory()) {
                    if (!out.exists() && !out.mkdirs()) {
                        throw new IOException("Cannot create folder " + out.getAbsolutePath());
                    }
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("Cannot create folder " + parent.getAbsolutePath());
                    }
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                        int read;
                        while ((read = zis.read(buffer)) != EOF) {
                            os.write(buffer, 0, read);
                            checkCancel(cancel);
                        }
                    }
                    if (entry.getTime() > 0) {
                        out.setLastModified(entry.getTime());
                    }
                }
                extractedAny = true;
                progress.onProgress("Extracting " + name);
                zis.closeEntry();
            }
        }
        if (!extractedAny) {
            throw new IOException("Archive is empty");
        }
        progress.onProgress("Extracted " + zip.getName());
    }

    static String extractWithTar(File archive, File destDir, ProgressListener progress,
                                 AtomicBoolean cancel)
            throws IOException, InterruptedException, CancelledException {
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new IOException("Cannot create folder " + destDir.getAbsolutePath());
        }
        String[] candidates = {
                TERMUX_PREFIX + "/bin/tar",
                TERMUX_PREFIX + "/bin/bsdtar",
                "/system/bin/tar"
        };
        String tarBinary = null;
        for (String candidate : candidates) {
            File file = new File(candidate);
            if (file.exists() && file.canExecute()) {
                tarBinary = candidate;
                break;
            }
        }
        if (tarBinary == null) {
            throw new IOException("tar command is not installed in Termux");
        }
        ProcessBuilder builder = new ProcessBuilder(
                tarBinary, "-xf", archive.getAbsolutePath(), "-C", destDir.getAbsolutePath());
        builder.redirectErrorStream(true);
        builder.environment().put("PATH", TERMUX_PREFIX + "/bin:/system/bin");
        Process process = builder.start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append('\n');
                checkCancel(cancel);
            }
            int exit = process.waitFor();
            if (cancel.get()) {
                throw new CancelledException();
            }
            if (exit != 0) {
                throw new IOException("tar failed (" + exit + "): " + output.toString().trim());
            }
        } finally {
            if (process.isAlive()) {
                process.destroy();
            }
        }
        progress.onProgress("Extracted " + archive.getName());
        return output.toString();
    }

    static List<File> search(File root, String query, AtomicBoolean cancel,
                             ProgressListener progress) throws CancelledException {
        List<File> results = new ArrayList<>();
        String needle = query.toLowerCase(Locale.US);
        searchWalk(root, needle, results, cancel, progress, 0);
        return results;
    }

    private static void searchWalk(File dir, String needle, List<File> results,
                                   AtomicBoolean cancel, ProgressListener progress, int depth)
            throws CancelledException {
        if (results.size() >= 1000 || depth > 40) {
            return;
        }
        checkCancel(cancel);
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        progress.onProgress("Searching " + dir.getAbsolutePath());
        for (File kid : kids) {
            checkCancel(cancel);
            if (kid.getName().toLowerCase(Locale.US).contains(needle)) {
                results.add(kid);
                if (results.size() >= 1000) {
                    return;
                }
            }
            if (kid.isDirectory() && !isSymlink(kid)) {
                searchWalk(kid, needle, results, cancel, progress, depth + 1);
                if (results.size() >= 1000) {
                    return;
                }
            }
        }
    }

    static String sha256(File file, AtomicBoolean cancel) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[COPY_BUFFER];
            int read;
            while ((read = in.read(buffer)) != EOF) {
                digest.update(buffer, 0, read);
                checkCancel(cancel);
            }
        }
        byte[] bytes = digest.digest();
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    static String readText(File file, int maxBytes) throws IOException {
        long length = file.length();
        if (length > maxBytes) {
            throw new IOException("File is too large for the editor (max "
                    + formatSize(maxBytes) + ")");
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[(int) Math.min(length, maxBytes)];
            int total = 0;
            while (total < buffer.length) {
                int read = in.read(buffer, total, buffer.length - total);
                if (read == EOF) break;
                total += read;
            }
            return new String(buffer, 0, total, StandardCharsets.UTF_8);
        }
    }
}
