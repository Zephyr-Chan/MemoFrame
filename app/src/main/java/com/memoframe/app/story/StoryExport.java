package com.memoframe.app.story;

import com.memoframe.app.media.MediaOutput;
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
        Bitmap bitmap = new StoryRenderer(context).render(story, 4096, cancel);
        String mime = png ? "image/png" : "image/jpeg";
        try {
            String filename = "MemoFrame-" + UUID.randomUUID() + (png ? ".png" : ".jpg");
            Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Uri uri = MediaOutput.publish(context, collection, "Pictures/MemoryApp", filename, mime, cancel, stream -> {
                Bitmap.CompressFormat format = png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
                if (!bitmap.compress(format, 92, stream)) throw new IOException("Could not write rendered image");
            });
            try {
                store.recordExport(story.id(), uri, mime);
                return new Result(uri, mime, true);
            } catch (android.database.sqlite.SQLiteException failedIndex) {
                return new Result(uri, mime, false);
            }
        } finally {
            bitmap.recycle();
        }
    }

    public static void share(Context context, Uri uri, String mime) {
        Intent send = new Intent(Intent.ACTION_SEND).setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(context.getContentResolver(), "MemoFrame", uri));
        context.startActivity(Intent.createChooser(send, "分享作品"));
    }
}
