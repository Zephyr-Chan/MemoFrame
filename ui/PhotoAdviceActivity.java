package com.memoframe.app.ui;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.media.PhotoSignals;
import java.util.ArrayList;
import java.util.List;

/** Offline baseline; it intentionally makes no semantic composition claims. */
public final class PhotoAdviceActivity extends ToolActivity {
    private record Item(Photo photo,PhotoSignals.Result signals) {}
    private List<Item> current=List.of();
    private final java.util.Map<Long,TextView> cloudNotes=new java.util.HashMap<>();
    private final android.os.CancellationSignal local=new android.os.CancellationSignal();
    private android.os.CancellationSignal cloud;
    private long filterRevision;
    private boolean loading;
    @Override protected void onCreate(Bundle state){
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);title("选片参考");
        status.setText("本地规则分析：技术参考值不代表审美评分，也不能识别主体与构图。 ");
        TextView intro=SocialUi.text(this,"先选一组照片\n查看亮暗分布与封面适配建议",17,0xff77786e);
        intro.setGravity(android.view.Gravity.CENTER);content(intro);
        action("自动选片／调整来源",()->ChoiceSheet.show(this,"选片来源",new String[]{"重新检索最近 9 张","手动换一组","筛选排除相册"},-1,at->{
            if(at==0)autoLoad();else if(at==1)run(()->stores.memories.selectable(),photos->EventDialogs.photos(this,"选择分析照片",photos,1,9,this::analyze));
            else startActivity(new android.content.Intent(this,AlbumFilterActivity.class));
        }));
        action("云端 AI 解读前 3 张 · 发送缩略图",this::cloudAnalyze);
        action("AI 连接设置",()->startActivity(new android.content.Intent(this,ModelScopeSettingsActivity.class)));
        filterRevision=stores.preferences.getLong("album_rules_revision",0);autoLoad();
    }
    @Override protected void onResume(){super.onResume();long revision=stores.preferences.getLong("album_rules_revision",0);if(revision!=filterRevision){filterRevision=revision;autoLoad();}else if(!loading)enableActions(true);}
    private void autoLoad(){
        if(loading)return;loading=true;enableActions(false);status.setText("正在自动检索已授权相册…");
        current=List.of();cloudNotes.clear();TextView pending=SocialUi.text(this,"正在自动检索相册…",16,0xff77786e);pending.setGravity(android.view.Gravity.CENTER);content(pending);
        run(()->{stores.refreshMediaIndexIfNeeded(local,n->{},false);return stores.media.read("SELECT a.* FROM media_asset a WHERE "
                +com.memoframe.app.media.MediaLibrary.VISIBLE+" AND a.source_access<>'TRASHED' AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id) ORDER BY a.captured_at DESC,a.id DESC LIMIT 9");},photos->{
            loading=false;if(photos.isEmpty()){enableActions(true);status.setText("暂无可分析照片，请允许系统相册访问或调整筛选；不会自动上传相册。");return;}analyze(photos);
        },error->{loading=false;enableActions(true);status.setText(errorMessage(error));});
    }
    private void analyze(List<Photo> photos){
        enableActions(false);status.setText("正在读取缩略图并分析…");
        run(()->{
            List<Item> results=new ArrayList<>();
            for(Photo photo:photos){
                local.throwIfCanceled();
                var bitmap=PhotoBitmaps.decode(getContentResolver(),photo.uri(getFilesDir()),384);
                try{int w=bitmap.getWidth(),h=bitmap.getHeight();int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
                    results.add(new Item(photo,PhotoSignals.measure(pixels,w,h)));
                }finally{bitmap.recycle();}
            }
            return results;
        },this::show,error->{enableActions(true);status.setText(errorMessage(error));});
    }
    private void show(List<Item> items){
        current=List.copyOf(items);cloudNotes.clear();
        enableActions(true);status.setText("技术参考 · 缩略图规则分析，按选片顺序展示；低分不代表照片没有价值。");
        ScrollView scroll=new ScrollView(this);LinearLayout list=SocialUi.column(this);scroll.addView(list);content(scroll);
        for(Item item:items){
            LinearLayout card=SocialUi.column(this);card.setPadding(18,18,18,22);card.setBackgroundResource(com.memoframe.app.R.drawable.timeline_card);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.bottomMargin=SocialUi.dp(this,14);list.addView(card,cp);
            card.addView(SocialUi.image(this,item.photo()),new LinearLayout.LayoutParams(-1,SocialUi.dp(this,190)));
            var data=item.signals();
            TextView heading=SocialUi.text(this,"技术参考 "+data.score()+" / 100",18,0xff262b28);heading.setPadding(0,18,0,12);card.addView(heading);
            card.addView(SocialUi.text(this,String.format(java.util.Locale.ROOT,"近黑区域 %.1f%% · 近白区域 %.1f%%",data.dark()*100,data.light()*100),12,0xff767b74));
            String tip=PhotoSignals.coverAdvice(data);
            if(data.dark()>.35)tip+="\n暗部占比较高，可检查重要细节；夜景、剪影可能是有意表达。";
            if(data.light()>.25)tip+="\n亮部占比较高，可检查重要细节；雪景、白墙或高调摄影可能是有意表达。";
            TextView note=SocialUi.text(this,tip,14,0xff555b53);note.setPadding(0,16,0,6);note.setLineSpacing(6,1);card.addView(note);
            TextView cloudNote=SocialUi.text(this,"",14,0xff4e5a77);cloudNote.setPadding(0,12,0,4);cloudNote.setVisibility(android.view.View.GONE);
            card.addView(cloudNote);cloudNotes.put(item.photo().id(),cloudNote);
        }
    }
    private void cloudAnalyze(){
        var settings=new com.memoframe.app.ai.ModelScopeSettings(this);
        if(!settings.hasToken()||settings.model().isBlank()){startActivity(new android.content.Intent(this,ModelScopeSettingsActivity.class));return;}
        if(current.isEmpty()){status.setText("还没有可分析的照片");return;}
        var targets=List.copyOf(current.subList(0,Math.min(3,current.size())));cloud=new android.os.CancellationSignal();var active=cloud;
        enableActions(false);status.setText("正在发送前 "+targets.size()+" 张缩略图到 ModelScope…");
        run(()->{
            var client=new com.memoframe.app.ai.ModelScopeClient(this);java.util.Map<Long,String> results=new java.util.LinkedHashMap<>();
            for(Item item:targets){active.throwIfCanceled();results.put(item.photo().id(),com.memoframe.app.ai.ModelScopeClient.readable(client.analyze(item.photo(),active)));}
            return results;
        },results->{if(cloud!=active)return;cloud=null;enableActions(true);status.setText("云端 AI 建议 · 可能有误，请核对画面；不会自动修改作品或删除照片");
            results.forEach((id,text)->{var view=cloudNotes.get(id);if(view!=null){view.setText(text);view.setVisibility(android.view.View.VISIBLE);}});
        },error->{if(cloud!=active)return;cloud=null;enableActions(true);status.setText(errorMessage(error));});
    }
    @Override protected void onPause(){if(cloud!=null){cloud.cancel();cloud=null;}super.onPause();}
    @Override protected void onDestroy(){local.cancel();if(cloud!=null)cloud.cancel();super.onDestroy();}
}
