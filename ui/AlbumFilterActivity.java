package com.memoframe.app.ui;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.memoframe.app.media.AlbumRules;
import java.util.HashSet;
import java.util.Set;

/** User-opened exclusion settings; no app selection dialog is shown during automatic scanning. */
public final class AlbumFilterActivity extends ToolActivity {
    private final CancellationSignal cancellation=new CancellationSignal();
    private final Set<String> excluded=new HashSet<>();
    @Override protected void onCreate(Bundle state){
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);title("相册筛选");status.setText("默认允许所有系统已授权相册。勾选下面要排除的相册；不会删除文件。");
        run(()->stores.albumRules.discover(cancellation),albums->{
            excluded.clear();for(var album:albums)if(album.excluded())excluded.add(album.key());
            ScrollView scroll=new ScrollView(this);LinearLayout list=SocialUi.column(this);scroll.addView(list);content(scroll);
            for(var album:albums){
                CheckBox check=new CheckBox(this);check.setText(album.name()+" · "+album.photos()+" 张照片 / "+album.videos()+" 个视频\n"+album.path());
                check.setPadding(8,16,8,16);check.setTextSize(14);check.setChecked(album.excluded());list.addView(check);
                check.setOnCheckedChangeListener((button,value)->{if(value)excluded.add(album.key());else excluded.remove(album.key());});
            }
            if(albums.isEmpty())list.addView(SocialUi.text(this,"暂无可读取的系统相册。请在 Android 权限设置中允许访问照片／视频。",15,0xff767b74));
            if(albums.isEmpty())action("系统访问权限",()->startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
            action("保存排除设置",()->{
                enableActions(false);Set<String> chosen=Set.copyOf(excluded);
                run(()->{stores.albumRules.save(albums,chosen);stores.preferences.edit().remove("last_media_scan_at").remove("last_video_scan_at").putLong("album_rules_revision",System.currentTimeMillis()).apply();return true;},ok->finish());
            });
            action("全部允许",()->{
                enableActions(false);run(()->{stores.albumRules.save(albums,Set.of());stores.preferences.edit().remove("last_media_scan_at").remove("last_video_scan_at").putLong("album_rules_revision",System.currentTimeMillis()).apply();return true;},ok->finish());
            });
        });
    }
    @Override protected void onDestroy(){cancellation.cancel();super.onDestroy();}
}
