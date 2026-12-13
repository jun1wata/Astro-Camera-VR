package com.jun1wata.astrocameravr;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.database.Cursor;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

final class SerTree implements Ser16.Target {
    private final ContentResolver resolver;
    private final Uri folder;
    private Uri current;
    private ParcelFileDescriptor fd;

    SerTree(ContentResolver resolver, Uri tree, String day) throws IOException {
        this(resolver, tree, day, null);
    }

    SerTree(ContentResolver resolver, Uri tree, String day, String subfolder) throws IOException {
        this.resolver = resolver;
        String id = DocumentsContract.getTreeDocumentId(tree);
        if ("com.android.externalstorage.documents".equals(tree.getAuthority())
                && (id.startsWith("primary:") || id.startsWith("home:")))
            throw new IOException("Quest本体の代わりにSSDを選択してください");
        Uri base = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        Uri date = childFolder(resolver, tree, base, id, day);
        folder = subfolder == null ? date : childFolder(resolver, tree, date,
                DocumentsContract.getDocumentId(date), subfolder);
    }

    private static Uri childFolder(ContentResolver resolver, Uri tree, Uri base, String id, String day)
            throws IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        Uri found = null;
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor rows = resolver.query(children, columns, null, null, null)) {
            if (rows == null) throw new IOException("Cannot list drive");
            while (rows.moveToNext()) {
                if (!day.equals(rows.getString(1))) continue;
                if (found != null || !DocumentsContract.Document.MIME_TYPE_DIR.equals(rows.getString(2)))
                    throw new IOException("Conflicting date folder: " + day);
                found = DocumentsContract.buildDocumentUriUsingTree(tree, rows.getString(0));
            }
        }
        if (found == null) {
            found = DocumentsContract.createDocument(resolver, base, DocumentsContract.Document.MIME_TYPE_DIR, day);
            if (found == null) throw new IOException("Cannot create date folder: " + day);
            try (Cursor row = resolver.query(found, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null)) {
                if (row == null || !row.moveToFirst() || !day.equals(row.getString(0)))
                    throw new IOException("Unexpected destination folder name: " + day);
            }
        }
        return found;
    }

    @Override public String reserveStem(String stem) throws IOException {
        String id = DocumentsContract.getDocumentId(folder);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, id);
        String column = DocumentsContract.Document.COLUMN_DISPLAY_NAME;
        var existing = new java.util.HashSet<String>();
        try (Cursor rows = resolver.query(children, new String[]{column}, null, null, null)) {
            if (rows == null) throw new IOException("Cannot list recording filenames");
            while (rows.moveToNext()) {
                String name = rows.getString(0);
                if (name != null) existing.add(name.toLowerCase(java.util.Locale.ROOT));
            }
        }
        return SerRecordingInfo.unique(stem, name -> existing.contains(name.toLowerCase(java.util.Locale.ROOT)));
    }

    private boolean exactName(Uri uri, String name) {
        String column = DocumentsContract.Document.COLUMN_DISPLAY_NAME;
        try (Cursor row = resolver.query(uri, new String[]{column}, null, null, null)) {
            return row != null && row.moveToFirst() && name.equals(row.getString(0));
        }
    }

    @Override public void metadata(String name, byte[] utf8) throws IOException {
        // Never roll back a successfully published SER when its companion TXT fails.
        current = null;
        try {
            try (FileChannel channel = create(name + ".part")) {
                Ser16.writeAll(channel, utf8);
                channel.force(true);
            }
            complete(name);
            current = null;
        } finally {
            if (current != null) {
                try { complete(null); } catch (IOException | RuntimeException ignored) {}
            }
        }
    }

    public FileChannel create(String name) throws IOException {
        fd = null;
        current = DocumentsContract.createDocument(resolver, folder, "application/octet-stream", name);
        if (current == null) throw new IOException("SSD create");
        try {
            if (!exactName(current, name)) throw new IOException("Unexpected destination name: " + name);
            fd = resolver.openFileDescriptor(current, "rw");
            if (fd == null) throw new IOException("SSD open");
            return new ParcelFileDescriptor.AutoCloseOutputStream(fd).getChannel();
        } catch (IOException | RuntimeException e) {
            if (fd != null) {
                try { fd.close(); } catch (IOException ignored) {}
                fd = null;
            }
            try { complete(null); } catch (IOException | RuntimeException ignored) {}
            throw e;
        }
    }

    public long space() {
        if (fd != null) {
            try {
                android.system.StructStatVfs s = android.system.Os.fstatvfs(fd.getFileDescriptor());
                if (s.f_blocks > 0) return s.f_bavail * s.f_frsize;
            } catch (android.system.ErrnoException ignored) {}
        }
        return Long.MAX_VALUE;
    }

    public void complete(String name) throws IOException {
        if (name == null) {
            if (!DocumentsContract.deleteDocument(resolver, current)) throw new IOException("SSD delete");
            current = null;
        } else {
            Uri moved = DocumentsContract.renameDocument(resolver, current, name);
            if (moved == null) throw new IOException("SSD rename");
            current = moved;
            if (!exactName(moved, name)) throw new IOException("Unexpected finalized name: " + name);
        }
    }

    void copyStill(String id, Path raw, Path png, Path metadata) throws IOException {
        Path[] files = {raw, png, metadata};
        String[] suffixes = {".raw", ".png", ".txt"};
        Uri[] written = new Uri[files.length];
        boolean ok = false;
        try {
            for (int i = 0; i < files.length; i++) {
                written[i] = DocumentsContract.createDocument(resolver, folder, "application/octet-stream",
                        id + suffixes[i] + ".part");
                if (written[i] == null) throw new IOException("Create still image: " + suffixes[i]);
                try (OutputStream out = resolver.openOutputStream(written[i], "w")) {
                    if (out == null || Files.copy(files[i], out) != Files.size(files[i]))
                        throw new IOException("Copy still image: " + suffixes[i]);
                }
            }
            // Publish the metadata marker last, just like the private saved-image store.
            for (int i = 0; i < files.length; i++) {
                Uri next = DocumentsContract.renameDocument(resolver, written[i], id + suffixes[i]);
                if (next == null) throw new IOException("Finalize still image: " + suffixes[i]);
                written[i] = next;
            }
            ok = true;
        } finally {
            if (!ok) {
                for (Uri uri : written) {
                    if (uri == null) continue;
                    try { DocumentsContract.deleteDocument(resolver, uri); }
                    catch (IOException | RuntimeException ignored) {}
                }
            }
        }
    }

    void writeFlat(String name, byte[] raw, FrameFormat format) throws IOException {
        try {
            StillRgb mosaic = new StillRgb(raw, format, "", true);
            try (FileChannel channel = create(name + ".part")) {
                PngEncoder.write(java.nio.channels.Channels.newOutputStream(channel), mosaic);
                channel.force(true);
            }
            complete(name);
            current = null;
        } finally {
            if (current != null) {
                try { complete(null); } catch (IOException | RuntimeException ignored) {}
            }
        }
    }

    void probe() throws IOException {
        String base = "AVR_TEST_" + UUID.randomUUID();
        try {
            try (FileChannel channel = create(base + ".ser.part")) {
                Ser16.writeAll(channel, new byte[178]);
                channel.position(38);
                Ser16.writeAll(channel, new byte[]{1,2,3,4});
                channel.force(true);
            }
            complete(base + ".ser");
            try (InputStream in = resolver.openInputStream(current)) {
                if (in == null) throw new IOException("SSD read");
                for (int i=0; i<178; i++)
                    if (in.read() != (i>=38 && i<=41 ? i-37 : 0)) throw new IOException("SSD seek/read");
            }
        } finally {
            if (current != null) complete(null);
        }
    }
}
