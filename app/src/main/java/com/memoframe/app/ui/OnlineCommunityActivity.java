package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.media.Photo;
import com.memoframe.app.social.CommunityClient;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** The online community connects to a configured MemoFrame service. */
public final class OnlineCommunityActivity extends ToolActivity {
    private CommunityClient client;
    private String scope="all";
    private volatile int generation;
    private boolean sending;
    private LinearLayout panel;
    private final List<Photo> chosen=new ArrayList<>();
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);client=new CommunityClient(this);
        if(client.signedIn() && getIntent().getBooleanExtra("entry_login",false))WelcomeActivity.enter(this);
        else if (client.signedIn()) {
            if (getIntent().getBooleanExtra("inbox", false)) notifications();
            else if (getIntent().getBooleanExtra("albums", false)) albums();
            else feed();
        } else login();
    }
    private LinearLayout screen(String heading,String caption){
        generation++;clearActions();title(heading);status.setText(caption);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        panel=PhotoViews.column(this);panel.setPadding(dp(4),dp(8),dp(4),dp(24));scroll.addView(panel);content(scroll);return panel;
    }
    private TextView label(LinearLayout parent,String value,int size){
        TextView text=PhotoViews.text(this,value,size,0xff24252b);text.setPadding(0,dp(6),0,dp(6));parent.addView(text);return text;
    }
    private Button button(LinearLayout parent,String text,Runnable click){
        Button result=new Button(this);result.setText(text);result.setAllCaps(false);result.setOnClickListener(v->click.run());parent.addView(result,new LinearLayout.LayoutParams(-1,dp(48)));return result;
    }
    private EditText field(LinearLayout parent,String hint,String value,int type){
        EditText input=new EditText(this);input.setText(value);input.setHint(hint);input.setInputType(type);input.setPadding(dp(8),dp(10),dp(8),dp(10));parent.addView(input,new LinearLayout.LayoutParams(-1,-2));return input;
    }
    private void login(){
        LinearLayout form=screen("在线账户","连接服务器后，好友与动态可跨设备同步。");
        String local = android.os.Build.FINGERPRINT.contains("generic")
                || android.os.Build.MODEL.contains("sdk_gphone") || android.os.Build.HARDWARE.contains("ranchu")
                ? "http://10.0.2.2:8765" : "http://127.0.0.1:8765";
        EditText endpoint = field(form, "服务器 HTTPS 地址", client.endpoint().isEmpty() ? local : client.endpoint(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        endpoint.setSingleLine();
        button(form, "检查服务器连接", () -> {
            String address = endpoint.getText().toString().trim().replaceAll("/+$", "");
            int token = ++generation;
            status.setText("正在检查连接…");
            run(() -> CommunityClient.checkHealth(address), ok -> {
                if (token != generation) return;
                status.setText(ok ? "已连接，可以登录或注册" : "请检查服务器地址");
            }, error -> {
                if (token == generation) status.setText("连接失败。请先启动电脑上的社群服务，并检查地址或 USB 连接");
            });
        });
        EditText name=field(form,"昵称（注册时填写）","",InputType.TYPE_CLASS_TEXT);
        EditText login=field(form,"账号 / 邮箱 / 手机号","",InputType.TYPE_CLASS_TEXT);
        EditText password=field(form,"密码（至少 8 字符）","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSaveEnabled(false);
        EditText code=field(form,"邮箱验证码（可选）","",InputType.TYPE_CLASS_NUMBER);
        code.setSaveEnabled(false);
        button(form,"登录",()->authenticate(false,endpoint,name,login,password,code));
        button(form,"注册",()->authenticate(true,endpoint,name,login,password,code));
        button(form,"发送邮箱验证码",()->ChoiceSheet.show(this,"验证码用途",new String[]{"注册邮箱","验证码登录","重置密码"},-1,at->sendCode(endpoint,login,new String[]{"register","login","reset"}[at])));
        button(form,"使用邮箱验证码登录",()->emailAuth(endpoint,login,code,password,false));
        button(form,"重置密码",()->emailAuth(endpoint,login,code,password,true));
        button(form,"游客登录",()->{if(!sending)WelcomeActivity.enter(this);});
        label(form,"邮箱验证码需服务器配置 SMTP。手机号也可作为密码登录名。",12);
    }
    private void authenticate(boolean register,EditText endpoint,EditText name,EditText login,EditText password,EditText code){
        if(sending)return;
        try{client.endpoint(endpoint.getText().toString());}catch(Exception error){status.setText(error.getMessage());return;}
        String user=login.getText().toString(),secret=password.getText().toString(),display=name.getText().toString(),verification=code.getText().toString();
        sending=true;status.setText("正在连接账户…");
        run(()->{client.authenticate(register,user,secret,display,verification);return true;},ok->{sending=false;password.setText("");if(getIntent().getBooleanExtra("entry_login",false))WelcomeActivity.enter(this);else feed();},error->{sending=false;failed(error);});
    }
    private boolean configure(EditText endpoint){
        if(sending)return false;
        try{client.endpoint(endpoint.getText().toString());return true;}
        catch(Exception error){status.setText(error.getMessage());return false;}
    }
    private void sendCode(EditText endpoint,EditText email,String purpose){
        if(!configure(endpoint))return;
        String address=email.getText().toString();sending=true;status.setText("正在请求验证码…");
        run(()->{client.sendEmailCode(address,purpose);return true;},ok->{sending=false;status.setText("若邮箱符合条件，请查收验证码，60 秒后可重发");},error->{sending=false;failed(error);});
    }
    private void emailAuth(EditText endpoint,EditText email,EditText code,EditText password,boolean reset){
        if(!configure(endpoint))return;
        String address=email.getText().toString(),verification=code.getText().toString(),secret=password.getText().toString();
        sending=true;status.setText("正在验证邮箱…");
        run(()->{if(reset)client.resetPassword(address,verification,secret);else client.emailLogin(address,verification);return true;},ok->{
            sending=false;code.setText("");password.setText("");
            if(reset)status.setText("密码已重置，请使用新密码登录");
            else if(getIntent().getBooleanExtra("entry_login",false))WelcomeActivity.enter(this);else feed();
        },error->{sending=false;failed(error);});
    }
    private void deleteOnlineAccount(){
        EditText password=new EditText(this);password.setHint("输入当前账户密码");password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setSaveEnabled(false);
        new AlertDialog.Builder(this).setTitle("注销在线账户")
                .setMessage("此操作将永久删除服务器上的账户、动态、好友关系和互动记录。")
                .setView(password).setNegativeButton("取消",null).setPositiveButton("确认注销",(dialog,which)->{
                    String secret=password.getText().toString();enableActions(false);
                    run(()->{client.deleteAccount(secret);return true;},ok->WelcomeActivity.enter(this),error->{enableActions(true);failed(error);});
                }).show();
    }
    private void failed(Exception error){
        status.setText(error instanceof IllegalArgumentException?error.getMessage():"连接服务失败，请检查服务器地址和网络");
        if(!client.signedIn()&&!client.endpoint().isBlank()){action("返回登录",this::login);}
    }
    private void albums() { openAlbum(0); }

    private void openAlbum(long id) {
        startActivity(new android.content.Intent(this, SharedAlbumActivity.class).putExtra("album_id", id));
    }
    private void navigation(){
        action("共同回忆相册",this::albums);
        action("动态",this::feed);action("发布动态",this::compose);action("好友与申请",this::friends);action("互动通知",this::notifications);
        action("刷新在线会话",()->run(()->{client.refreshSession();return true;},ok->status.setText("会话已续期"),this::failed));
        action("注销在线账户",this::deleteOnlineAccount);
        action("退出登录／游客模式",()->new AlertDialog.Builder(this).setTitle("切换为游客？")
                .setMessage("退出当前在线账户，回到本机相册和记忆。")
                .setNegativeButton("取消",null).setPositiveButton("退出",(d,w)->{
                    enableActions(false);
                    run(()->{try{client.logout();}finally{client.clearSession();}return true;},ok->WelcomeActivity.enter(this),error->WelcomeActivity.enter(this));
                }).show());
    }
    private void feed(){
        if(!client.signedIn()){login();return;}
        LinearLayout list=screen("在线社群",client.name());navigation();
        LinearLayout tabs=new LinearLayout(this);list.addView(tabs);
        for(String value:new String[]{"all","friend","mine"}){
            Button tab=new Button(this);tab.setAllCaps(false);tab.setText(value.equals("all")?"All":value.equals("friend")?"Friend":"Mine");
            tab.setBackground(PhotoViews.roundedBackground(this,scope.equals(value)?0xff304eb7:0xfff2f4fa,23));
            tab.setTextColor(scope.equals(value)?0xffffffff:0xff475066);tab.setEnabled(!scope.equals(value));tabs.addView(tab,new LinearLayout.LayoutParams(0,dp(48),1));tab.setOnClickListener(v->{scope=value;feed();});
        }
        LinearLayout shortcuts=new LinearLayout(this);list.addView(shortcuts);
        PhotoViews.addAction(this,shortcuts).setText("＋ 发动态");
        shortcuts.getChildAt(0).setOnClickListener(v->compose());
        var albums=PhotoViews.addAction(this,shortcuts);albums.setText("共同相册");albums.setOnClickListener(v->albums());
        var people=PhotoViews.addAction(this,shortcuts);people.setText("好友");people.setOnClickListener(v->friends());
        LinearLayout columns = new LinearLayout(this);
        columns.setPadding(0, dp(12), 0, 0);
        columns.setBaselineAligned(false);
        list.addView(columns);
        for (int i = 0; i < 2; i++) {
            columns.addView(PhotoViews.column(this), new LinearLayout.LayoutParams(0, -2, 1));
        }
        fetchFeed(list, columns, 0, generation);
    }
    private void fetchFeed(LinearLayout list, LinearLayout columns, long before,int token){
        run(()->client.request("GET","/posts?scope="+scope+(before>0?"&before="+before:""),null).getJSONArray("items"),items->{
            if(token!=generation)return;
            if(items.length()==0)label(list,"暂时没有动态",15);
            for(int i=0;i<items.length();i++){
                JSONObject item=items.optJSONObject(i);if(item==null)continue;
                renderPost((LinearLayout) columns.getChildAt(i % 2),item,token);
            }
            if(items.length()==30){long next=items.optJSONObject(items.length()-1).optLong("id");Button more=button(list,"加载更多",()->{});more.setOnClickListener(v->{list.removeView(more);fetchFeed(list,columns,next,token);});}
        },this::failed);
    }
    private void renderPost(LinearLayout list,JSONObject post,int token){
        long id = post.optLong("id");
        LinearLayout card = PhotoViews.column(this);
        card.setBackground(PhotoViews.roundedBackground(this, 0xffffffff, 16));
        card.setClipToOutline(true);
        card.setOnClickListener(v -> detail(post));
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(3), dp(2), dp(3), dp(9));
        list.addView(card, params);
        int count = post.optInt("photo_count");
        if (count > 0) {
            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundColor(0xffeceef5);
            card.addView(cover, new LinearLayout.LayoutParams(-1, dp(id % 2 == 0 ? 168 : 202)));
            loadImage(cover, id, 0, token);
        }
        var caption = PhotoViews.column(this);
        caption.setPadding(dp(9), dp(3), dp(9), dp(6));
        card.addView(caption);
        if (!post.optString("body").isBlank()) {
            var text = label(caption, post.optString("body"), 15);
            text.setMaxLines(3);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        var name = label(caption, post.optString("name") + (count > 1 ? "  ·  " + count + " 张" : ""), 12);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextColor(0xff605e71);
        label(caption, PhotoViews.formatPostTime(post.optLong("created")), 11).setTextColor(0xff828390);
        LinearLayout row = new LinearLayout(this);
        caption.addView(row);
        var like=PhotoViews.addAction(this,row);like.setTextSize(12);
        Runnable render=()->{
            boolean liked=post.optBoolean("liked");
            like.setText((liked?"♥  ":"♡  ")+post.optInt("likes"));
            like.setTextColor(liked?0xffda4564:0xff313549);
            like.setContentDescription(liked?"取消喜欢":"喜欢");
        };
        render.run();
        like.setOnClickListener(v->{
            boolean desired=!post.optBoolean("liked");like.setEnabled(false);
            run(()->client.request("POST","/posts/"+id+"/like",new JSONObject().put("liked",desired)),ok->{
                if(token!=generation)return;
                try{post.put("liked",desired).put("likes",post.optInt("likes")+(desired?1:-1));}catch(org.json.JSONException ignored){}
                render.run();like.setEnabled(true);
            },error->{like.setEnabled(true);failed(error);});
        });
        var comment=PhotoViews.addAction(this,row);comment.setTextSize(12);comment.setText("评论   "+post.optInt("comments"));
        comment.setOnClickListener(v->{
            EditText editor=new EditText(this);editor.setHint("回应 "+post.optString("name")+"…");
            var dialog=new AlertDialog.Builder(this).setTitle("写评论").setView(editor).setNegativeButton("取消",null).setPositiveButton("发送",null).create();
            dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(send->{
                String message=editor.getText().toString().trim();
                if(message.isEmpty()){editor.setError("写点内容再发送");return;}
                send.setEnabled(false);
                run(()->client.request("POST","/posts/"+id+"/comments",new JSONObject().put("body",message)),ok->{
                    dialog.dismiss();
                    if(token!=generation)return;
                    try{post.put("comments",post.optInt("comments")+1);}catch(org.json.JSONException ignored){}
                    comment.setText("评论   "+post.optInt("comments"));status.setText("评论已发送");
                },e->{send.setEnabled(true);editor.setError(errorMessage(e));});
            }));dialog.show();
        });
        for (var control : new TextView[]{like, comment}) {
            control.setBackgroundResource(android.R.drawable.list_selector_background);
            control.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
        }
    }
    private void loadImage(ImageView image,long id,int position,int token){
        boolean thumbnail = image.getScaleType() == ImageView.ScaleType.CENTER_CROP;
        run(() -> {
            if (token != generation) return null;
            byte[] bytes = client.photo(id, position);
            var options = new android.graphics.BitmapFactory.Options();
            options.inSampleSize = 1;
            if (thumbnail) {
                options.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                options.inJustDecodeBounds = false;
                if (Math.max(options.outWidth, options.outHeight) >= 960) options.inSampleSize = 2;
            }
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        }, bitmap -> {
            if (token == generation && image.isAttachedToWindow()) image.setImageBitmap(bitmap);
            else if (bitmap != null) bitmap.recycle();
        }, error -> {
            if (token == generation) image.setContentDescription("图片暂时无法读取");
        });
    }
    private void detail(JSONObject post){
        long id=post.optLong("id");LinearLayout list=screen(post.optString("name"),"动态详情");navigation();int token=generation;
        label(list,post.optString("body"),17);
        for(int i=0;i<post.optInt("photo_count");i++){
            ImageView image=PhotoViews.fullImage(this);var params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=dp(12);list.addView(image,params);loadImage(image,id,i,token);
        }
        EditText note=field(list,"写评论…","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        button(list,"发送评论",()->{if(sending)return;String message=note.getText().toString();sending=true;run(()->client.request("POST","/posts/"+id+"/comments",new JSONObject().put("body",message)),ok->{sending=false;detail(post);},error->{sending=false;failed(error);});});
        run(()->client.request("GET","/posts/"+id+"/comments",null).getJSONArray("items"),comments->{if(token!=generation)return;for(int i=0;i<comments.length();i++){JSONObject value=comments.optJSONObject(i);label(list,value.optString("name")+"  ·  "+value.optString("body"),14);}},this::failed);
        if(client.id().equals(post.optString("author")))action("删除动态",()->new AlertDialog.Builder(this).setTitle("删除自己的动态？").setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->run(()->client.request("DELETE","/posts/"+id,null),ok->feed(),this::failed)).show());
    }
    private void compose(){
        if(!client.signedIn()){login();return;}
        LinearLayout form=screen("发布动态","选择可见范围，所选照片将上传至服务器。");navigation();chosen.clear();String key=java.util.UUID.randomUUID().toString();
        EditText body=field(form,"写下今天的故事…","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);body.setMinLines(4);
        Spinner visibility=new Spinner(this);visibility.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"公开","好友可见","仅自己"}));form.addView(visibility);
        TextView count=label(form,"已选 0 张照片",14);
        button(form,"选择照片（最多 9 张）",()->run(()->{stores.index.photos(new android.os.CancellationSignal());return stores.memories.selectable();},photos->EventDialogs.photos(this,"选择要分享的照片",photos,1,9,selection->{chosen.clear();chosen.addAll(selection);count.setText("已选 "+chosen.size()+" 张照片");}),this::failed));
        button(form,"确认发布",()->{
            if(sending)return;String text=body.getText().toString();String selected=new String[]{"PUBLIC","FRIENDS","PRIVATE"}[visibility.getSelectedItemPosition()];List<Photo> images=List.copyOf(chosen);
            sending=true;status.setText("正在准备并上传选中的照片…");
            run(()->{
                JSONArray data = CommunityClient.encodePhotos(this, images);
                return client.request("POST","/posts",new JSONObject().put("body",text).put("visibility",selected).put("photos",data).put("key",key));
            },ok->{sending=false;scope="mine";feed();},error->{sending=false;failed(error);});
        });
    }
    private void friends(){
        LinearLayout list=screen("好友", "我的 ID · "+client.id());navigation();int token=generation;
        button(list,"复制我的 ID",()->{var clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MemoFrame ID",client.id()));status.setText("已复制我的 ID");});
        EditText peer=field(list,"输入好友 ID","",InputType.TYPE_CLASS_TEXT);
        button(list,"发送好友申请",()->requestFriend(peer.getText().toString(),"request"));
        run(()->client.request("GET","/friends",null).getJSONArray("items"),items->{
            if(token!=generation)return;for(int i=0;i<items.length();i++){
                JSONObject row=items.optJSONObject(i);boolean outgoing=client.id().equals(row.optString("sender"));String id=outgoing?row.optString("receiver"):row.optString("sender");
                if("BLOCKED".equals(row.optString("status"))){label(list,row.optString("name")+" · 已屏蔽",16);button(list,"解除屏蔽",()->requestFriend(id,"unblock"));continue;}
                boolean accepted="ACCEPTED".equals(row.optString("status"));label(list,row.optString("name")+" · "+(accepted?"好友":outgoing?"等待接受":"新的好友申请"),16);
                if(!accepted&&!outgoing)button(list,"接受",()->requestFriend(id,"accept"));
                button(list,accepted?"解除好友":outgoing?"撤回申请":"拒绝",()->requestFriend(id,"remove"));
                if(accepted)button(list,"屏蔽",()->new AlertDialog.Builder(this).setTitle("屏蔽该用户？").setNegativeButton("取消",null).setPositiveButton("屏蔽",(d,w)->requestFriend(id,"block")).show());
            }
        },this::failed);
    }
    private void requestFriend(String id,String action){
        if(sending)return;sending=true;run(()->client.request("POST","/friends",new JSONObject().put("id",id.trim()).put("action",action)),ok->{sending=false;friends();},error->{sending=false;failed(error);});
    }
    private void notifications(){
        LinearLayout list=screen("互动通知","好友、相册与动态互动");navigation();int token=generation;
        button(list,"全部标记已读",()->run(()->client.request("POST","/notifications",new JSONObject()),ok->notifications(),this::failed));
        run(()->client.request("GET","/notifications",null).getJSONArray("items"),items->{
            if(token!=generation)return;if(items.length()==0)label(list,"暂时没有新消息",14);
            for(int i=0;i<items.length();i++){
                JSONObject row=items.optJSONObject(i);String kind=switch(row.optString("kind")){case "FRIEND_REQUEST"->"申请成为好友";case "FRIEND_ACCEPTED"->"接受了好友申请";case "ALBUM_INVITE"->"邀请你加入共同相册";case "ALBUM_PHOTOS"->"在共同相册添加了照片";case "LIKE"->"喜欢你的动态";default->"评论了你的动态";};
                TextView notice=label(list,(row.optInt("read")==0?"●  ":"")+row.optString("name")+" "+kind+"\n"+PhotoViews.formatPostTime(row.optLong("created")),14);
                if(row.optString("kind").startsWith("ALBUM_"))notice.setOnClickListener(v -> openAlbum(row.optLong("album_id")));
                else if(row.optString("kind").startsWith("FRIEND"))notice.setOnClickListener(v->friends());
            }
        },this::failed);
    }
}
