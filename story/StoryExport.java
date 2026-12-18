package com.memoframe.app.story;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.ClipData;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import java.io.IOException;
import java.util.UUID;

public final class StoryExport {
    private StoryExport() {}

    public record Result(Uri uri, String mime, boolean indexed) {}

    public static Result save(Context context, StoryStore store, Story story, boolean png, CancellationSignal cancel) throws IOException {
        var resolver = context.getContentResolver();
        Bitmap bitmap = new StoryRenderer(context).render(story, 4096, cancel);
        Uri uri = null;
        boolean published = false;
        String mime = png ? "image/png" : "image/jpeg";
        try {
            cancel.throwIfCanceled();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "MemoFrame-" + UUID.randomUUID() + (png ? ".png" : ".jpg"));
            values.put(MediaStore.Images.Media.MIME_TYPE, mime);
            values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MemoryApp");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            if (uri == null) throw new IOException("MediaStore did not create output");
            try (var stream = resolver.openOutputStream(uri)) {
                if (stream == null || !bitmap.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 92, stream)) {
                    throw new IOException("Could not write rendered image");
                }
            }
            cancel.throwIfCanceled();
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) throw new IOException("Could not publish rendered image");
            published = true;
            try {
                store.recordExport(story.id(), uri, mime);
                return new Result(uri, mime, true);
            } catch (android.database.sqlite.SQLiteException failedIndex) {
                return new Result(uri, mime, false);
            }
        } finally {
            bitmap.recycle();
            if (!published && uri != null) resolver.delete(uri, null, null); // This app's incomplete output only.
        }
    }

    public static void share(Context context, Uri uri, String mime) {
        Intent send = new Intent(Intent.ACTION_SEND).setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(context.getContentResolver(), "MemoFrame", uri));
        context.startActivity(Intent.createChooser(send, "分享作品"));
    }
}
