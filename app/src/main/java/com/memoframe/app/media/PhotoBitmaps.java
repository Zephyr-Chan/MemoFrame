package com.memoframe.app.media;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import java.io.File;
import java.io.IOException;

/** 按目标尺寸解码照片，供缩略图和大图页面使用。 */
public final class PhotoBitmaps {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private PhotoBitmaps() {}

    /** 先估算原图与目标显示尺寸的比例，按需采样解码以控制占用。 */
    public static Bitmap decode(ContentResolver resolver, Uri uri, int limit) throws IOException {
        if (uri == null) throw new IOException("照片当前不可访问");
        ImageDecoder.Source source = "file".equals(uri.getScheme())
                ? ImageDecoder.createSource(new File(uri.getPath())) : ImageDecoder.createSource(resolver, uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            double ratio = (double) limit / Math.max(width, height);
            if (ratio < 1) decoder.setTargetSize(Math.max(1, (int)(width * ratio)), Math.max(1, (int)(height * ratio)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }
}
