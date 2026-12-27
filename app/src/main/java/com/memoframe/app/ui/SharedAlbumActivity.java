package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.os.Bundle;
import android.widget.*;

import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.social.CommunityClient;
import org.json.*;
import java.util.*;
import static com.memoframe.app.ui.PhotoViews.*;

/** 展示相册和成员身份，按当前权限提供邀请、上传与管理操作。 */
public final class SharedAlbumActivity extends ToolActivity {
    private CommunityClient client;
    private int generation;
    private boolean busy;
    private long album;
    private String name;

    /** 初始化共同相册的页面容器与返回行为，按当前入口显示相册列表或指定相册。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        client=new CommunityClient(this);
        if(!client.signedIn()){finish();return;}
        findViewById(com.memoframe.app.R.id.back).setOnClickListener(v->back());
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            /** 先处理当前页面的选择或子层级，再决定是否交给系统返回。 */
            @Override public void handleOnBackPressed(){back();}
        });
        home();
    }
    /** 回到上一级内容，位于最外层时退出当前页面。 */
    private void back(){if(album==0)finish();else home();}
    /** 初始化当前页的内容区域。 */
    private LinearLayout page(String heading){
        generation++;
        title(heading);
        clearActions();
        ScrollView scroll=new ScrollView(this);
        LinearLayout list=column(this);
        scroll.addView(list);content(scroll);
        return list;
    }
    /** 添加一个可点击选项并连接对应操作。 */
    private void option(LinearLayout list,String value,Runnable click){
        TextView item=text(this,value,15,0xff26385f);
        item.setBackground(roundedBackground(this,0xffeef1fc,16));
        int pad=dp(15);
        item.setPadding(pad,pad,pad,pad);
        item.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(10);list.addView(item,lp);
    }
    /** 列出本账号可查看或参与的共同相册。 */
    private void home(){
        long target = getIntent().getLongExtra("album_id", 0);
        getIntent().removeExtra("album_id");
        album=0;
        var list=page("共同回忆");
        action("刷新邀请",this::home);
        int token=generation;
        status.setText("在线共享 · 仅受邀并接受的好友可加入");
        option(list,"＋  创建共享相册",()->{
            EditText title=new EditText(this);title.setHint("相册名称");
            new AlertDialog.Builder(this).setTitle("一起记录什么？").setView(title).setNegativeButton("取消",null)
                    .setPositiveButton("创建",(d,w)->send("/albums","title",title.getText().toString().trim(),this::home)).show();
        });
        run(()->client.request("GET","/albums",null).getJSONArray("items"),items->{
            if(token!=generation)return;
            for(int i=0;i<items.length();i++){
                var row=items.optJSONObject(i);
                long id=row.optLong("id");
                String title=row.optString("title");
                if (target == id && row.optInt("active") != 0) {
                    album = id;
                    name = title;
                    showAlbum();
                    return;
                }
                if(row.optInt("active")==0){
                    option(list,row.optString("name")+" 邀请你加入「"+title+"」 · "+role(row.optString("role")),()->
                        ChoiceSheet.show(this,title,new String[]{"接受邀请","拒绝邀请"},-1,k->send("/albums/"+id+(k==0?"/accept":"/leave"),"","",this::home)));
                }else option(list,title+"    ·    "+role(row.optString("role"))+"     ›",()->{album=id;name=title;showAlbum();});
            }
            if(items.length()==0)list.addView(text(this,"创建一本相册，邀请好友一起放入照片。",15,0xff697386));
        });
    }
    /** 根据成员身份取得相册可用权限。 */
    private String role(String role){return switch(role){case "OWNER"->"创建者";case "EDITOR"->"可添加";default->"只读";};}
    /** 读取共同相册的成员角色和已上传内容，按权限展示编辑操作。 */
    private void showAlbum(){
        var list=page(name);
        int token=generation;
        String path="/albums/"+album;
        status.setText("正在同步照片…");
        run(()->client.request("GET",path,null),data->{
            if(token!=generation)return;
            String access=data.optString("role");
            boolean owner="OWNER".equals(access);
            var photos=data.optJSONArray("photos");
            status.setText(role(access)+"  ·  "+photos.length()+" 张照片");
            if(owner)option(list,"邀请好友  /  管理权限",()->manage(data.optJSONArray("members"),path));
            if(!"VIEWER".equals(access))option(list,"＋  添加照片",()->upload(path,token));
            option(list,"刷新相册",this::showAlbum);
            action(owner?"解散相册":"退出相册",()->new AlertDialog.Builder(this).setTitle(owner?"解散并删除全部共享副本？":"退出相册？")
                    .setMessage(owner?"本机原片保留。":"已贡献的照片保留在相册中。")
                    .setNegativeButton("取消",null).setPositiveButton("确认",(d,w)->change(owner?"DELETE":"POST",owner?path:path+"/leave",JSONObject::new,this::home)).show());
            renderPage(list,photos,0,token,owner,access,path);
        },e->{if(token==generation){home();status.setText(errorMessage(e));}});
    }
    /** 将当前相册页内容与操作绑定到界面。 */
    private void renderPage(LinearLayout list,JSONArray photos,int first,int token,boolean owner,String access,String path){
            int end=Math.min(first+12,photos.length());
            for(int i=first;i<end;i++){
                var item=photos.optJSONObject(i);
                long photo=item.optLong("id"),selected=album;
                ImageView image=fullImage(this);
                image.setMinimumHeight(dp(92));image.setAdjustViewBounds(true);list.addView(image,new LinearLayout.LayoutParams(-1,-2));
                boolean remove=owner||("EDITOR".equals(access)&&client.id().equals(item.optString("actor")));
                var author=text(this,item.optString("name")+(remove?"     ·     移除照片":""),14,0xff475582);
                author.setPadding(0,dp(10),0,dp(22));list.addView(author);
                if(remove)author.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("移除这张共享照片？")
                        .setNegativeButton("取消",null).setPositiveButton("移除",(d,w)->change("DELETE",path+"/photos/"+photo,JSONObject::new,this::showAlbum)).show());
                image.addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener(){
                    /** 视图尺寸变化后重新检查可见区域，决定是否补充下一页内容。 */
                    @Override public void onLayoutChange(android.view.View view,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                        view.removeOnLayoutChangeListener(this);
                        run(()->client.albumPhoto(selected,photo),bytes->{
                            if(token==generation)com.bumptech.glide.Glide.with(image).load(bytes).diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.NONE).skipMemoryCache(true).override(1024).fitCenter().into(image);
                        },e->{if(token==generation)author.setText("加载失败，请刷新相册");});
                    }
                });
            }
            if(end<photos.length()){
                option(list,"继续查看照片",()->{
                    list.removeViewAt(list.getChildCount()-1);
                    renderPage(list,photos,end,token,owner,access,path);
                });
            }
    }
    /** 按当前成员权限列出相册管理操作，所选变更交给服务端确认。 */
    private void manage(JSONArray members,String path){
        int token=generation;
        run(()->client.request("GET","/friends",null).getJSONArray("items"),friends->{
            if(token!=generation)return;
            var names=new ArrayList<String>();var ids=new ArrayList<String>();
            for(int i=0;i<friends.length();i++){
                var friend=friends.optJSONObject(i);
                if(!"ACCEPTED".equals(friend.optString("status")))continue;
                String peer=friend.optString("sender").equals(client.id())?friend.optString("receiver"):friend.optString("sender");
                String info="邀请";
                for(int j=0;j<members.length();j++){
                    var member=members.optJSONObject(j);
                    if(peer.equals(member.optString("person")))info=(member.optInt("active")==1?"":"待接受 · ")+role(member.optString("role"));
                }
                names.add(friend.optString("name")+"  ·  "+info);ids.add(peer);
            }
            if(names.isEmpty()){status.setText("请先在在线社群添加好友");return;}
            ChoiceSheet.show(this,"相册成员",names.toArray(new String[0]),-1,i->
                ChoiceSheet.show(this,names.get(i),new String[]{"只读","可添加与移除自己的照片","移除成员或撤回邀请"},-1,k->
                    change("POST",path+"/members",()->new JSONObject().put("id",ids.get(i)).put("role",new String[]{"VIEWER","EDITOR","REMOVE"}[k]),this::showAlbum)));
        });
    }
    /** 将用户选中的照片提交到当前共同相册，成功后重读相册内容。 */
    private void upload(String path,int token){
        run(()->stores.memories.selectable(),choices->{
            if(token!=generation)return;
            EventDialogs.photos(this,"上传到共享相册 · 最多 6 张",choices,1,6,selected->{
                if(token!=generation)return;
                status.setText("正在上传所选照片…");
                change("POST", path + "/photos",
                        () -> new JSONObject().put("photos", CommunityClient.encodePhotos(this, selected)),
                        this::showAlbum);
            });
        });
    }
    /** 向相册接口提交当前操作，请求完成后更新相册或成员列表。 */
    private void send(String path,String key,String value,Runnable done){
        change("POST",path,()->key.isEmpty()?new JSONObject():new JSONObject().put(key,value),done);
    }
    /** 应用本次变更并刷新对应内容。 */
    private void change(String method,String path,java.util.concurrent.Callable<JSONObject> payload,Runnable done){
        if(busy)return;
        int token=generation;busy=true;
        run(()->client.request(method,path,payload.call()),ok->{busy=false;if(token==generation)done.run();},
                e->{busy=false;if(token==generation)status.setText(errorMessage(e));});
    }
}
