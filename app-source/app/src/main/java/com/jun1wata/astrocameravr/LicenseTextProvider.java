package com.jun1wata.astrocameravr;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Provides a clipboard text stream when a license is too large for a Binder transaction. */
public final class LicenseTextProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return "text/plain"; }

    @Override public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        return new AssetFileDescriptor(openFile(uri, mode), 0, AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> segments = uri.getPathSegments();
        String path = segments.size() == 1 ? segments.get(0) : null;
        if (!"r".equals(mode) || !LicenseDocuments.safePath(path)) throw new FileNotFoundException();
        InputStream input;
        try {
            input = getContext().getAssets().open(LicenseDocuments.ROOT + path);
        } catch (IOException e) {
            throw new FileNotFoundException(path);
        }
        try {
            return openPipeHelper(uri, "text/plain", null, input, (pipe, u, mime, options, stream) -> {
                try (stream; var output = new ParcelFileDescriptor.AutoCloseOutputStream(pipe)) {
                    android.os.FileUtils.copy(stream, output);
                } catch (IOException ignored) {
                    // A clipboard reader may close its end before consuming the entire document.
                }
            });
        } catch (FileNotFoundException | RuntimeException e) {
            try { input.close(); } catch (IOException ignored) { }
            throw e;
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        return null;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
