package com.termux.multisplit.feature_file_manager;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;

/**
 * Read-only content provider used to hand files to other apps (open with / share)
 * through grantable content:// URIs.
 *
 * This lives in the base APK because the merged base manifest registers the provider and Android
 * instantiates content providers at process startup. Keeping it in base means removing the
 * feature_file_manager split cannot crash the app on launch.
 */
public final class FileContentProvider extends ContentProvider {
    public static final String AUTHORITY = "com.termux.multisplit.filemanager";

    public static Uri uriFor(File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("file")
                .appendQueryParameter("path", file.getAbsolutePath())
                .build();
    }

    private static boolean isSymlink(File file) {
        if (file == null) return false;
        try {
            StructStat stat = Os.lstat(file.getAbsolutePath());
            return OsConstants.S_ISLNK(stat.st_mode);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static File resolveFile(Uri uri) throws FileNotFoundException {
        String path = uri == null ? null : uri.getQueryParameter("path");
        if (path == null || path.isEmpty() || !path.startsWith("/")) {
            throw new FileNotFoundException("Missing file path");
        }
        File file = new File(path);
        if (!file.exists() && !isSymlink(file)) {
            throw new FileNotFoundException("File not found: " + path);
        }
        return file;
    }

    private static String mimeType(File file) {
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
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            String mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                name.substring(dot + 1));
            if (mapped != null) return mapped;
        }
        return "application/octet-stream";
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveFile(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] requested = projection;
        if (requested == null || requested.length == 0) {
            requested = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        }
        String[] columns = new String[requested.length];
        Object[] row = new Object[requested.length];
        for (int i = 0; i < requested.length; i++) {
            String column = requested[i];
            columns[i] = column;
            if (OpenableColumns.DISPLAY_NAME.equals(column)) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(column)) {
                row[i] = file.isDirectory() ? null : file.length();
            } else {
                row[i] = null;
            }
        }
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        try {
            return mimeType(resolveFile(uri));
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolveFile(uri);
        if (file.isDirectory()) {
            throw new FileNotFoundException("Cannot open a folder as a file");
        }
        if (mode != null && (mode.contains("w") || mode.contains("t") || mode.contains("a"))) {
            throw new SecurityException("File provider is read-only");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
