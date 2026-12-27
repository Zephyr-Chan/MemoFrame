package com.memoframe.app.media;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.OutputStream;

/** 负责向系统媒体库发布导出文件，失败时回收本次未完成的记录。
 * Owns only the new MediaStore entry. The caller records it in the archive after publication. */
public final class MediaOutput {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private MediaOutput() {}

    public interface Writer<E extends Exception> {
        /** 约定编码方把成品写到给定流，创建条目和发布文件由外层负责。 */
        void write(OutputStream stream) throws E;
    }

    /** 把本次生成的图片写入系统媒体集合，输出编码器由调用参数决定。 */
    public static <E extends Exception> Uri image(Context context, String filename, String mime,
                                                  Writer<E> writer) throws IOException, E {
        return publish(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/MemoFrame",
                filename, mime, null, writer);
    }

    /**
     * 先创建待发布记录，再交给写入回调输出内容。
     * 只有写完才发布，失败时清除这次记录。通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     */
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
