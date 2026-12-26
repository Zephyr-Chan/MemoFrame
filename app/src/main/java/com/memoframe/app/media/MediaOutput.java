package com.memoframe.app.media;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.OutputStream;

/** Owns only the new MediaStore entry. The caller records it in the archive after publication. */
public final class MediaOutput {
    private MediaOutput() {}

    public interface Writer<E extends Exception> {
        void write(OutputStream stream) throws E;
    }

    public static <E extends Exception> Uri image(Context context, String filename, String mime,
                                                  Writer<E> writer) throws IOException, E {
        return publish(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/MemoFrame",
                filename, mime, null, writer);
    }

    public static <E extends Exception> Uri publish(Context context, Uri collection, String directory,
            String filename, String mime, CancellationSignal cancel, Writer<E> writer) throws IOException, E {
        var resolver = context.getContentResolver();
        var values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, directory);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        if (cancel != null) cancel.throwIfCanceled();
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("无法创建作品");
        boolean published = false;
        try {
            try (var stream = resolver.openOutputStream(uri)) {
                if (stream == null) throw new IOException("无法写入作品");
                writer.write(stream);
            }
            if (cancel != null) cancel.throwIfCanceled();
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) throw new IOException("无法发布作品");
            published = true;
            return uri;
        } finally {
            if (!published) resolver.delete(uri, null, null);
        }
    }
}
