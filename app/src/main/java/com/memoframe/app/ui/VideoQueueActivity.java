package com.memoframe.app.ui;

import android.app.Activity;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.R;
import com.memoframe.app.media.VideoStore.Clip;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/** 展示待整理视频封面，按用户勾选批量处理。 */
public final class VideoQueueActivity extends ToolActivity {
    private long[] requested = new long[0];
    private final Set<Long> selected = new HashSet<>();
    private final androidx.activity.result.ActivityResultLauncher<IntentSenderRequest> trash =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result -> {
                long[] ids = this.requested;
                this.requested = new long[0];
                if (result.getResultCode() != Activity.RESULT_OK) { show("已取消系统回收"); return; }
                run(() -> {
                    int confirmed = 0;
                    for (long id : ids) if (stores.videos.confirm(id)) confirmed++;
                    return confirmed;
                }, count -> { selected.clear(); show("已确认回收 " + count + " 个视频"); });
            });

    /** 绑定待清理视频和勾选栏。具体入口见 show。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null && state.getLongArray("requested") != null) requested = state.getLongArray("requested");
        title("视频待清理");
        show("");
    }

    /** 把 requested 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLongArray("requested",requested);
        super.onSaveInstanceState(state);
    }

    /** 展示当前选择的内容。可从「选择」、「申请回收所选视频」定位这段界面代码。 */
    private void show(String result) {
        run(() -> stores.videos.feed("queue"), items -> {
            status.setText((result.isEmpty()?"":result+"\n") + (items.isEmpty() ? "没有待清理的视频" :
                    items.size()+" 个视频，勾选后可批量申请系统回收"));
            LinearLayout list = new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.addView(list);
            for (Clip clip : items) {
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10),dp(8),dp(10),dp(8));
                row.setBackgroundResource(R.drawable.row_background);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1,-2);
                rowParams.bottomMargin = dp(8);
                list.addView(row,rowParams);
                ImageView cover = new ImageView(this);
                cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cover.setBackgroundResource(R.drawable.shape_photo);
                cover.setClipToOutline(true);
                row.addView(cover,new LinearLayout.LayoutParams(dp(112),dp(78)));
                Glide.with(this).asBitmap().load(clip.uri()).frame(0).centerCrop().into(cover);
                TextView info = new TextView(this);
                info.setText(clip.name()+"\n"+VideoPlayback.clock((int)clip.duration())+" · "+
                        android.text.format.Formatter.formatFileSize(this,clip.size()));
                info.setTextColor(getColor(R.color.ink));
                info.setTextSize(13);
                info.setPadding(dp(10),0,dp(4),0);
                row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
                CheckBox check = new CheckBox(this);
                check.setChecked(selected.contains(clip.id()));
                check.setContentDescription("选择"+clip.name());
                row.addView(check);
                check.setOnCheckedChangeListener((button,checked) -> {
                    if (checked) selected.add(clip.id()); else selected.remove(clip.id());
                });
                info.setOnClickListener(v -> options(clip));
                cover.setOnClickListener(v -> options(clip));
            }
            content(scroll);
            clearActions();
            action("撤销所选标记（"+selected.size()+"）",() -> unmark(items));
            var remove = action("申请回收所选视频",() -> requestTrash(items));
            remove.setEnabled(!selected.isEmpty());
        });
    }

    /** 从待处理队列中撤回指定视频。 */
    private void unmark(List<Clip> items) {
        List<Long> ids = new ArrayList<>(selected);
        run(() -> {
            for (long id : ids) stores.videos.mark(id,false);
            return true;
        },ok -> { selected.clear(); show("已撤销所选标记"); });
    }

    /** 将本次选中的视频地址交给系统确认，返回后再同步队列。这里提交的是本次选中的 URI，最终状态要等系统确认后再核对。 */
    private void requestTrash(List<Clip> items) {
        List<Clip> chosen = items.stream().filter(item -> selected.contains(item.id())).collect(java.util.stream.Collectors.toList());
        if (chosen.isEmpty()) return;
        if (chosen.stream().anyMatch(item -> !item.system() || item.favorite()) || !stores.videos.allowed()) {
            show("部分所选视频无法访问，请检查权限");
            return;
        }
        new AlertDialog.Builder(this).setTitle("申请回收 " + chosen.size() + " 个视频")
                .setMessage("Android 会显示系统确认窗口。确认后才会将视频移入回收站。")
                .setNegativeButton("取消",null).setPositiveButton("继续",(dialog,which) -> run(() -> {
                    List<android.net.Uri> uris = chosen.stream().map(Clip::uri).collect(java.util.stream.Collectors.toList());
                    return MediaStore.createTrashRequest(getContentResolver(),uris,true).getIntentSender();
                },sender -> {
                    requested = chosen.stream().mapToLong(Clip::id).toArray();
                    trash.launch(new IntentSenderRequest.Builder(sender).build());
                })).show();
    }


    /** 列出当前项目可使用的操作。这里提交的是本次选中的 URI，最终状态要等系统确认后再核对。 */
    private void options(Clip item) {
        new AlertDialog.Builder(this).setTitle(item.name()).setMessage("仅处理所选视频。系统确认前，原文件会保留。")
                .setNegativeButton("返回",null).setNeutralButton("撤销标记",(d,i) -> run(() -> {
                    stores.videos.mark(item.id(),false);
                    return true;
                },ok -> show("已撤销标记"))).setPositiveButton("申请回收",(d,i) -> run(() -> {
                    if (!item.system() || item.favorite() || !stores.videos.allowed())
                        throw new IllegalArgumentException("无法访问，请重新授权扫描视频");
                    return MediaStore.createTrashRequest(getContentResolver(),List.of(item.uri()),true).getIntentSender();
                },sender -> {
                    requested = new long[]{item.id()};
                    trash.launch(new IntentSenderRequest.Builder(sender).build());
                })).show();
    }
}
