package com.memoframe.app.ui;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import com.memoframe.app.media.Photo;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 把可供其他应用读取的媒体地址交给系统分享面板。 */
final class PhotoShare {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private PhotoShare() {}

    /** 先确定发起分享所需的读取或保存条件，满足后再将照片地址交给系统分享入口。 */
    static Intent request(Context context, List<Photo> photos) {
        if (photos.isEmpty()) throw new IllegalArgumentException("请先选择照片");
        ArrayList<Uri> streams = new ArrayList<>();
        ClipData clip = null;
        for (Photo item : photos) {
            Uri uri = item.privatePath() == null ? item.uri(context.getFilesDir())
                    : FileProvider.getUriForFile(context, context.getPackageName() + ".images",
                            new File(context.getFilesDir(), item.privatePath()));
            if (uri == null || !"content".equals(uri.getScheme())) throw new IllegalArgumentException("照片当前不可分享");
            streams.add(uri);
            if (clip == null) clip = ClipData.newRawUri("拾忆", uri);
            else clip.addItem(new ClipData.Item(uri));
        }
        Intent send = streams.size() == 1
                ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, streams.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams);
        send.setClipData(clip);
        return send.setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** 确定本次操作的候选。 */
    static void choose(Context context, List<Photo> photos) {
        try { context.startActivity(Intent.createChooser(request(context, photos), "分享照片")); }
        catch (RuntimeException e) { Toast.makeText(context, "照片暂时无法分享", Toast.LENGTH_SHORT).show(); }
    }
}
