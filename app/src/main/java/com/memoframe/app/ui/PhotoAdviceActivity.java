package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.media.PhotoSignals;
import java.util.ArrayList;
import java.util.List;

/** 从选片结果生成构图和质量建议，并提供进一步创作入口。
 * Offline baseline; it intentionally makes no semantic composition claims. */
public final class PhotoAdviceActivity extends ToolActivity {
    private record Item(Photo photo,PhotoSignals.Result signals,String subjects) {}
    private List<Item> current=List.of();
    private final java.util.Map<Long,TextView> cloudNotes=new java.util.HashMap<>();
    private final java.util.Map<Long,org.json.JSONObject> visualResults=new java.util.HashMap<>();
    private final android.os.CancellationSignal local=new android.os.CancellationSignal();
    private android.os.CancellationSignal cloud;
    private long filterRevision;
    private boolean loading;
    /** 创建页面时准备从选片结果生成构图和质量建议。具体入口见 autoLoad。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);title("影像分析与选片");
        status.setText("本地规则分析：先计算清晰度、曝光技术参考，再本地识别主体。 ");
        TextView intro=PhotoViews.text(this,"自动检索相册\n本地选片不联网，云端解读由你开启",17,0xff77786e);
        intro.setGravity(android.view.Gravity.CENTER);content(intro);
        action("自动选片／调整来源",()->ChoiceSheet.show(this,"选片来源",new String[]{"从最近 36 张推荐 9 张","手动换一组","筛选排除相册"},-1,at->{
            if(at==0)autoLoad();else if(at==1)run(()->stores.memories.selectable(),photos->EventDialogs.photos(this,"选择分析照片",photos,1,9,this::analyze));
            else startActivity(new android.content.Intent(this,AlbumFilterActivity.class));
        }));
        action("云端解读前 3 张 · 优先复用缓存",this::cloudAnalyze);
        action("用推荐照片创建杂志",this::createMagazine);
        action("AI 连接设置",()->startActivity(new android.content.Intent(this,ModelScopeSettingsActivity.class)));
        filterRevision=stores.preferences.getLong("album_rules_revision",0);autoLoad();
    }
    /** 回到前台后刷新从选片结果生成构图和质量建议。具体入口见 autoLoad。 */
    @Override protected void onResume(){super.onResume();long revision=stores.preferences.getLong("album_rules_revision",0);if(revision!=filterRevision){filterRevision=revision;autoLoad();}else if(!loading)enableActions(true);}
    /** 按当前相册与授权情况决定是否自动加载选片。 */
    private void autoLoad(){
        if(loading)return;loading=true;enableActions(false);status.setText("正在自动检索已授权相册…");
        current=List.of();cloudNotes.clear();visualResults.clear();TextView pending=PhotoViews.text(this,"正在自动检索相册…",16,0xff77786e);pending.setGravity(android.view.Gravity.CENTER);content(pending);
        run(()->{stores.index.photos(local);return stores.media.adviceCandidates();},photos->{
            loading=false;if(photos.isEmpty()){enableActions(true);status.setText("暂无可分析照片，请允许系统相册访问或调整筛选；不会自动上传相册。");return;}analyze(photos);
        },error->{loading=false;enableActions(true);status.setText(errorMessage(error));});
    }
    /**
     * 读取本轮需要比较的照片，异步分析后按结果显示近似组和可处理记录。
     * 通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     */
    private void analyze(List<Photo> photos){
        loading=true;enableActions(false);status.setText("正在读取缩略图并分析…");
        run(()->{
            List<Item> results=new ArrayList<>();
            int examined=0;
            for(Photo photo:photos){
                local.throwIfCanceled();
                try {
                    var bitmap=PhotoBitmaps.decode(getContentResolver(),photo.uri(getFilesDir()),256);
                    try{int w=bitmap.getWidth(),h=bitmap.getHeight();int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
                        results.add(new Item(photo,PhotoSignals.measure(pixels,w,h),""));
                    }finally{bitmap.recycle();}
                }catch(java.io.IOException|SecurityException unavailable){/* Continue with readable photos. */}
                int done=++examined;runOnUiThread(()->{if(!isDestroyed())status.setText("技术评分 "+done+" / "+photos.size());});
            }
            results.sort(java.util.Comparator.comparingInt((Item item)->item.signals().score()).reversed());
            List<Item> best=new ArrayList<>(results.subList(0,Math.min(9,results.size())));
            try(var vision=new com.memoframe.app.ai.LocalVision(this)){
                for(int i=0;i<best.size();i++){
                    local.throwIfCanceled();Item item=best.get(i);
                    try{
                        var bitmap=PhotoBitmaps.decode(getContentResolver(),item.photo().uri(getFilesDir()),512);
                        try{best.set(i,new Item(item.photo(),item.signals(),com.memoframe.app.ai.LocalVision.describe(vision.detect(bitmap))));}
                        finally{bitmap.recycle();}
                    }catch(java.io.IOException|RuntimeException unreadable){local.throwIfCanceled();best.set(i,new Item(item.photo(),item.signals(),"识别暂不可用"));}
                }
            }catch(RuntimeException|LinkageError unavailable){local.throwIfCanceled();}
            results=best;
            return results;
        },items->{loading=false;show(items);},error->{loading=false;enableActions(true);status.setText(errorMessage(error));});
    }
    /** 把本次分析结果与选片预览组合起来，供用户查看建议后继续创作。 */
    private void show(List<Item> items){
        current=List.copyOf(items);cloudNotes.clear();visualResults.clear();
        if(items.isEmpty()){enableActions(true);status.setText("没有可以读取的照片");return;}
        enableActions(true);status.setText("技术参考 · 缩略图规则分析，按技术参考分排序 · EfficientDet-Lite0 主体识别");
        ScrollView scroll=new ScrollView(this);LinearLayout list=PhotoViews.column(this);scroll.addView(list);content(scroll);
        var usage=PhotoViews.text(this,"本地：清晰度、曝光分析与主体识别，不调用 API。\n云端：点击菜单开启，每次最多解读前 3 张；逐张发送最长边 1024 像素的缩略图，不携带原图 EXIF。相同照片、模型与提示版本会复用缓存。",13,0xff727883);
        usage.setPadding(0,0,0,PhotoViews.dp(this,18));usage.setLineSpacing(PhotoViews.dp(this,3),1);list.addView(usage);
        for(Item item:items){
            LinearLayout card=PhotoViews.column(this);card.setPadding(18,18,18,22);card.setBackgroundResource(com.memoframe.app.R.drawable.timeline_card);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.bottomMargin=PhotoViews.dp(this,14);list.addView(card,cp);
            card.addView(PhotoViews.thumbnail(this,item.photo()),new LinearLayout.LayoutParams(-1,PhotoViews.dp(this,190)));
            var data=item.signals();
            TextView heading=PhotoViews.text(this,"技术参考 "+data.score()+" / 100",18,0xff262b28);heading.setPadding(0,18,0,12);card.addView(heading);
            card.addView(PhotoViews.text(this,"本地识别 · "+(item.subjects().isBlank()?"当前设备模型未就绪":item.subjects()),13,0xff4d6455));
            card.addView(PhotoViews.text(this,String.format(java.util.Locale.ROOT,"近黑区域 %.1f%% · 近白区域 %.1f%%",data.dark()*100,data.light()*100),12,0xff767b74));
            String tip=PhotoSignals.coverAdvice(data);
            if(data.dark()>.35)tip+="\n暗部占比较高，可检查重要细节；夜景、剪影可能是有意表达。";
            if(data.light()>.25)tip+="\n亮部占比较高，可检查重要细节；雪景、白墙或高调摄影可能是有意表达。";
            TextView note=PhotoViews.text(this,tip,14,0xff555b53);note.setPadding(0,16,0,6);note.setLineSpacing(6,1);card.addView(note);
            TextView cloudNote=PhotoViews.text(this,"",14,0xff4e5a77);cloudNote.setPadding(0,12,0,4);cloudNote.setVisibility(android.view.View.GONE);
            card.addView(cloudNote);cloudNotes.put(item.photo().id(),cloudNote);
        }
    }
    /** 把建议保留的照片作为候选传到杂志入口，用户可继续调整选片。 */
    private void createMagazine(){
        if(current.isEmpty()||loading)return;
        List<Item> selected=List.copyOf(current);Item cover=selected.get(0);
        var result=visualResults.get(cover.photo().id());
        String style=cover.signals().aspect()>1.15?"PLATE":"EDITORIAL";
        String suggested="精选影像 · "+cover.photo().date();
        if(result!=null){
            String candidate=result.optString("cover_style");if(!candidate.isBlank())style=candidate;
            var titles=result.optJSONArray("title_candidates");if(titles!=null&&!titles.optString(0).isBlank())suggested=titles.optString(0);
        }
        android.widget.EditText title=new android.widget.EditText(this);title.setHint("杂志标题");title.setText(suggested);title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        android.widget.LinearLayout form=PhotoViews.column(this);form.setPadding(24,8,24,12);form.addView(title);
        android.widget.Spinner styles=new android.widget.Spinner(this);var values=com.memoframe.app.magazine.CoverStyle.values();
        styles.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,java.util.Arrays.stream(values).map(v->v.title).toArray(String[]::new)));
        styles.setSelection(com.memoframe.app.magazine.CoverStyle.valueOf(style).ordinal());form.addView(styles);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("创建 "+selected.size()+" 张照片的杂志").setView(form).setNegativeButton("取消",null).setPositiveButton("创建",(dialog,which)->{
            String name=title.getText().toString();String coverStyle=values[styles.getSelectedItemPosition()].name();
            enableActions(false);status.setText("正在排版精选照片…");
            run(()->{
                List<Photo> photos=selected.stream().map(Item::photo).collect(java.util.stream.Collectors.toList());
                long start=photos.stream().mapToLong(Photo::taken).min().orElseThrow(),end=photos.stream().mapToLong(Photo::taken).max().orElseThrow();
                long id=stores.magazines.create(name,"",start,end,photos);stores.magazines.coverStyle(id,coverStyle);return id;
            },id->{enableActions(true);startActivity(MagazineActivity.read(this,id));},error->{enableActions(true);status.setText(errorMessage(error));});
        }).show();
    }

    /**
     * 把本次主动提交的选片交给视觉模型，根据联网结果更新构图建议。
     * 通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     */
    private void cloudAnalyze(){
        if(loading||cloud!=null)return;
        var settings=new com.memoframe.app.ai.ModelScopeSettings(this);
        if(!settings.hasToken()||settings.model().isBlank()){startActivity(new android.content.Intent(this,ModelScopeSettingsActivity.class));return;}
        if(current.isEmpty()){status.setText("还没有可分析的照片");return;}
        var targets=List.copyOf(current.subList(0,Math.min(3,current.size())));cloud=new android.os.CancellationSignal();var active=cloud;
        enableActions(false);status.setText("正在检查前 "+targets.size()+" 张的缓存，未缓存照片才会发送缩略图…");
        run(()->{
            var client=new com.memoframe.app.ai.ModelScopeClient(this);int cached=0,fresh=0,failed=0;
            for(int i=0;i<targets.size();i++){
                active.throwIfCanceled();Item item=targets.get(i);int number=i+1;
                runOnUiThread(()->{if(cloud==active)status.setText("解读 "+number+" / "+targets.size()+" · 检查缓存或请求云端…");});
                try{
                    var result=client.analyzeResult(item.photo(),active,"技术参考 "+item.signals().score()+"/100；本地物体候选："+item.subjects());
                    if(result.cached())cached++;else fresh++;
                    runOnUiThread(()->{
                        if(cloud!=active)return;visualResults.put(item.photo().id(),result.result());var view=cloudNotes.get(item.photo().id());
                        if(view!=null){view.setText((result.cached()?"已复用缓存 · 本张未请求 API":"本次云端解读")+"\n"+com.memoframe.app.ai.ModelScopeClient.readable(result.result()));view.setVisibility(android.view.View.VISIBLE);}
                    });
                }catch(Exception error){
                    active.throwIfCanceled();failed++;String message=errorMessage(error);
                    runOnUiThread(()->{if(cloud!=active)return;var view=cloudNotes.get(item.photo().id());if(view!=null){view.setText("本张未完成 · "+message);view.setVisibility(android.view.View.VISIBLE);}});
                }
            }
            return "云端完成 "+fresh+" 张 · 缓存复用 "+cached+" 张"+(failed>0?" · 失败 "+failed+" 张（成功结果已保留）":" · 建议请核对画面");
        },message->{if(cloud!=active)return;cloud=null;enableActions(true);status.setText(message);
        },error->{if(cloud!=active)return;cloud=null;enableActions(true);status.setText(errorMessage(error));});
    }
    /** 失去焦点时，取消尚未完成的任务、清空不再使用的引用。 */
    @Override protected void onPause(){if(cloud!=null){cloud.cancel();cloud=null;}super.onPause();}
    /** 销毁时取消后台请求，取消后由父页面释放当前界面。 */
    @Override protected void onDestroy(){local.cancel();if(cloud!=null)cloud.cancel();super.onDestroy();}
}
