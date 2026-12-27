package com.memoframe.app.ui;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import com.memoframe.app.media.AlbumRules;

/** 列出可读取的相册，保存排除规则后让回顾重新筛选。
 * User-opened exclusion settings; no app selection dialog is shown during automatic scanning. */
public final class AlbumFilterActivity extends ToolActivity {
    private final CancellationSignal cancellation=new CancellationSignal();
    private final Set<String> excluded=new HashSet<>();
    /** 读取已有相册排除范围，显示相册勾选项和保存入口。具体入口见 save。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);title("相册筛选");status.setText("默认允许所有系统已授权相册。勾选下面要排除的相册；不会删除文件。");
        run(()->stores.albumRules.discover(cancellation),albums->{
            excluded.clear();for(var album:albums)if(album.excluded())excluded.add(album.key());
            ScrollView scroll=new ScrollView(this);LinearLayout list=PhotoViews.column(this);scroll.addView(list);content(scroll);
            for(var album:albums){
                CheckBox check=new CheckBox(this);check.setText(album.name()+" · "+album.photos()+" 张照片 / "+album.videos()+" 个视频\n"+album.path());
                check.setPadding(8,16,8,16);check.setTextSize(14);check.setChecked(album.excluded());list.addView(check);
                check.setOnCheckedChangeListener((button,value)->{if(value)excluded.add(album.key());else excluded.remove(album.key());});
            }
            if(albums.isEmpty())list.addView(PhotoViews.text(this,"暂无可读取的系统相册。请在 Android 权限设置中允许访问照片／视频。",15,0xff767b74));
            if(albums.isEmpty())action("系统访问权限",()->startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
            action("保存排除设置", () -> save(albums, Set.copyOf(excluded)));
            action("全部允许", () -> save(albums, Set.of()));
        });
    }

    /** 把用户在本页的勾选交给后台保存，处理中禁用重复提交，成功后再返回。 */
    private void save(List<AlbumRules.Album> albums, Set<String> chosen) {
        enableActions(false);
        run(() -> {
            stores.albumRules.save(albums, chosen);
            stores.index.albumsChanged();
            return null;
        }, ignored -> finish());
    }

    /** 销毁时取消后台请求，取消后由父页面释放当前界面。 */
    @Override protected void onDestroy(){cancellation.cancel();super.onDestroy();}
}
