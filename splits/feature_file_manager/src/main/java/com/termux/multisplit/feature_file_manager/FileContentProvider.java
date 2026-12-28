package com.termux.multisplit.feature_file_manager;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Read-only content provider used to hand files to other apps (open with / share)
 * through grantable content:// URIs.
 */
public final class FileContentProvider extends ContentProvider {
    static final String AUTHORITY = "com.termux.multisplit.filemanager";

    static Uri uriFor(File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("file")
                .appendQueryParameter("path", file.getAbsolutePath())
                .build();
    }

    private static File resolveFile(Uri uri) throws FileNotFoundException {
        String path = uri == null ? null : uri.getQueryParameter("path");
        if (path == null || path.isEmpty() || !path.startsWith("/")) {
            throw new FileNotFoundException("Missing file path");
        }
        File file = new File(path);
        if (!file.exists() && !FileUtils.isSymlink(file)) {
            throw new FileNotFoundException("File not found: " + path);
        }
        return file;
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
            File file = resolveFile(uri);
            return FileUtils.mimeType(file);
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
