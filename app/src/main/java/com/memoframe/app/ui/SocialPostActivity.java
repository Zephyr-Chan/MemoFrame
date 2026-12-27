package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.social.SocialStore;
import static com.memoframe.app.ui.PhotoViews.*;

/** 加载本机单帖和评论，处理喜欢、回复和作者操作。 */
public final class SocialPostActivity extends ToolActivity {
    private long postId;
    private boolean busy;
    /** 构造打开 SocialPostActivity 的 Intent，用 post 传递入口参数。 */
    public static Intent open(Context context,long id){return new Intent(context,SocialPostActivity.class).putExtra("post",id);}
    /** 从 Intent 读出入口参数，初始化当前帖子与评论。 */
    @Override protected void onCreate(Bundle state){super.onCreate(state);postId=getIntent().getLongExtra("post",-1);title("瞬间详情");}
    /** 每次返回前台都调用 load，保证显示的是本次返回时的内容。 */
    @Override protected void onResume(){super.onResume();load();}
    private record Detail(SocialStore.Post post,java.util.List<SocialStore.Comment> comments){}
    /**
     * 加载所需内容，根据选择打开 GalleryActivity。
     * 通过 Intent 的 ids、photo、safe_browse 传递这次操作所需参数。
     */
    private void load(){
        run(()->new Detail(stores.social.post(postId),stores.social.comments(postId)),data->{
            var post=data.post();ScrollView scroll=new ScrollView(this);LinearLayout page=column(this);page.setPadding(dp(8),dp(8),dp(8),dp(24));
            scroll.addView(page);content(scroll);
            LinearLayout author=new LinearLayout(this);author.setGravity(android.view.Gravity.CENTER_VERTICAL);
            if(post.avatar()!=null)author.addView(thumbnail(this,post.avatar()),new LinearLayout.LayoutParams(dp(40),dp(40)));
            var who=text(this,post.name()+"\n"+formatPostTime(post.created()),14,getColor(com.memoframe.app.R.color.ink));who.setPadding(dp(10),0,0,0);author.addView(who);page.addView(author);
            if(!post.body().isBlank()){
                var body=text(this,post.body(),18,getColor(com.memoframe.app.R.color.ink));body.setPadding(0,dp(20),0,dp(18));body.setTextIsSelectable(true);page.addView(body);
            }
            if(!post.photos().isEmpty()){
                for(var photo:post.photos()){
                    var image=fullImage(this,photo);
                    var params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=dp(12);page.addView(image,params);
                    image.setOnClickListener(v->startActivity(new Intent(this,GalleryActivity.class)
                            .putExtra("ids",post.photos().stream().mapToLong(com.memoframe.app.media.Photo::id).toArray())
                            .putExtra("photo",photo.id()).putExtra("safe_browse",true)));
                }
            }
            var note=text(this,(post.place().isBlank()?"":post.place()+" · ")+SocialStore.visibilityLabel(post.visibility())+" · 仅保存在本机",12,getColor(com.memoframe.app.R.color.muted));
            note.setPadding(0,dp(14),0,dp(18));page.addView(note);
            page.addView(text(this,"评论 · "+post.comments(),17,getColor(com.memoframe.app.R.color.ink)));
            if(data.comments().isEmpty())page.addView(text(this,"还没有评论，写下这一刻的感受。",13,getColor(com.memoframe.app.R.color.muted)));
            for(var comment:data.comments()){
                var row=text(this,comment.name()+" · "+formatPostTime(comment.created())+"\n"+comment.body(),14,getColor(com.memoframe.app.R.color.ink));
                row.setPadding(0,dp(12),0,dp(12));page.addView(row);
                if(SocialStore.SELF.equals(comment.author()))row.setOnLongClickListener(v->{new AlertDialog.Builder(this).setTitle("删除自己的评论？")
                        .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->run(()->{stores.social.deleteComment(comment.id());return true;},ok->load())).show();return true;});
            }
            status.setText(post.demo()?"演示动态 · 虚构人物与内容":"本机动态 · 在线互动尚未接入");clearActions();busy=false;
            action((post.liked()?"♥ 已喜欢":"♡ 喜欢")+" · "+post.likes(),()->{
                if(busy)return;busy=true;enableActions(false);run(()->{stores.social.like(postId);return true;},ok->load(),e->{busy=false;enableActions(true);status.setText(errorMessage(e));});
            });
            action("写评论",this::comment);
            if(SocialStore.SELF.equals(post.author()))action("删除动态",()->new AlertDialog.Builder(this).setTitle("删除这条动态？")
                    .setMessage("照片原件和记忆事件会保留。")
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->run(()->{stores.social.delete(postId);return true;},ok->finish())).show());
        },e->{status.setText(errorMessage(e));clearActions();});
    }
    /** 向当前动态添加评论。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
    private void comment(){
        EditText field=new EditText(this);field.setHint("写下评论…");field.setMaxLines(5);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("写评论 · 仅本机").setView(field)
                .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
            if(field.getText().toString().trim().isEmpty()){field.setError("写点内容再保存");return;}
            String commentText=field.getText().toString();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            run(()->{stores.social.comment(postId,commentText);return true;},ok->{dialog.dismiss();load();},e->{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);field.setError(errorMessage(e));});
        }));dialog.show();
    }
}
