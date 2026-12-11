package com.jun1wata.astrocameravr;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class GalleryStore implements SavedFileOps.Store {
    private final ContentResolver resolver;

    GalleryStore(ContentResolver resolver) { this.resolver = resolver; }

    @Override public SavedFileOps.Target create(String name, SavedFileOps.Kind kind) throws IOException {
        boolean image = kind == SavedFileOps.Kind.PNG;
        Uri collection = image ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        var values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, image ? "image/png"
                : kind == SavedFileOps.Kind.METADATA ? "text/plain" : "application/octet-stream");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                (image ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS) + "/Astro Camera VR/");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri item = resolver.insert(collection, values);
        if (item == null) throw new IOException("MediaStore登録に失敗しました");
        try (var row = resolver.query(item, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (row == null || !row.moveToFirst() || row.isNull(0)) throw new IOException("移動先の実ファイル名を確認できません");
            return new SavedFileOps.Target(item.toString(), row.getString(0));
        } catch (IOException | RuntimeException e) {
            try { resolver.delete(item, null, null); }
            catch (RuntimeException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }

    @Override public InputStream read(SavedFileOps.Target target) throws IOException {
        InputStream stream = resolver.openInputStream(Uri.parse(target.uri()));
        if (stream == null) throw new IOException("移動先を読み戻せません");
        return stream;
    }

    @Override public OutputStream write(SavedFileOps.Target target) throws IOException {
        OutputStream stream = resolver.openOutputStream(Uri.parse(target.uri()), "w");
        if (stream == null) throw new IOException("移動先を開けません");
        return stream;
    }

    @Override public void publish(SavedFileOps.Target target) throws IOException {
        var values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        if (resolver.update(Uri.parse(target.uri()), values, null, null) != 1) {
            throw new IOException("MediaStore公開に失敗しました");
        }
    }

    @Override public void discard(SavedFileOps.Target target) throws IOException {
        if (resolver.delete(Uri.parse(target.uri()), null, null) != 1) throw new IOException("未完了の移動先を削除できません");
    }
}
