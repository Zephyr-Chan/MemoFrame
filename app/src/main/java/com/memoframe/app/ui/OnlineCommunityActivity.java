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

/** 管理在线登录、好友、通知与帖子详情，网络请求完成后更新当前页面。
 * The online community connects to a configured MemoFrame service. */
public final class OnlineCommunityActivity extends ToolActivity {
    private CommunityClient client;
    private String scope="all";
    private volatile int generation;
    private boolean sending;
    private LinearLayout panel;
    private final List<Photo> chosen=new ArrayList<>();
    /** 读取本次要打开的社群子页，先根据账号状态决定是否登录，再分派到好友、动态或详情。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);client=new CommunityClient(this);
        if(client.signedIn() && getIntent().getBooleanExtra("entry_login",false))WelcomeActivity.enter(this);
        else if (client.signedIn()) {
            if (getIntent().hasExtra("post")) {
                try {
                    detail(new JSONObject(getIntent().getStringExtra("post")));
                } catch (org.json.JSONException invalid) {
                    finish();
                }
            } else if (getIntent().getBooleanExtra("compose",false)) compose();
            else if (getIntent().getBooleanExtra("friends",false)) friends();
            else if (getIntent().getBooleanExtra("account",false)) account();
            else if (getIntent().getBooleanExtra("inbox", false)) notifications();
            else if (getIntent().getBooleanExtra("albums", false)) albums();
            else feed();
        } else login();
    }
    /** 重用同一套滚动容器和标题栏，切到下一个在线功能时先释放上一页的内容和操作。 */
    private LinearLayout screen(String heading,String caption){
        generation++;clearActions();title(heading);status.setVisibility(android.view.View.VISIBLE);status.setText(caption);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        panel=PhotoViews.column(this);panel.setPadding(dp(4),dp(8),dp(4),dp(24));scroll.addView(panel);content(scroll);return panel;
    }
    /** 创建文字控件并设置内边距，随后加入当前容器。 */
    private TextView label(LinearLayout parent,String value,int size){
        TextView text=PhotoViews.text(this,value,size,0xff24252b);text.setPadding(0,dp(6),0,dp(6));parent.addView(text);return text;
    }
    /** 创建可点击的操作按钮。 */
    private Button button(LinearLayout parent,String text,Runnable click){
        Button result=new Button(this);result.setText(text);result.setAllCaps(false);result.setOnClickListener(v->click.run());parent.addView(result,new LinearLayout.LayoutParams(-1,dp(48)));return result;
    }
    /** 为用户输入创建带提示的编辑框。 */
    private EditText field(LinearLayout parent,String hint,String value,int type){
        EditText input=new EditText(this);input.setText(value);input.setHint(hint);input.setInputType(type);input.setPadding(dp(8),dp(10),dp(8),dp(10));parent.addView(input,new LinearLayout.LayoutParams(-1,-2));return input;
    }
    /** 显示服务器配置与登录表单，提交时读取当前账号和密码，验证通过后才进入在线内容。 */
    private void login(){
        LinearLayout form=screen("在线账户","登录用账号，昵称用于展示。");
        EditText endpoint = field(form, "服务器 HTTPS 地址", client.endpoint(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        endpoint.setSingleLine();
        endpoint.setTextSize(14);
        endpoint.setSelectAllOnFocus(true);
        endpoint.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        button(form, "检查服务器连接", () -> {
            String address = endpoint.getText().toString().trim().replaceAll("/+$", "");
            int token = ++generation;
            status.setText("正在检查连接…");
            run(() -> CommunityClient.checkHealth(address), ok -> {
                if (token != generation) return;
                status.setText(ok ? "已连接，可以登录或注册" : "请检查服务器地址");
            }, error -> {
                if (token == generation) status.setText("连接失败，请检查网络和服务器地址后重试");
            });
        });
        EditText name=field(form,"昵称（注册时填写）","",InputType.TYPE_CLASS_TEXT);
        EditText login=field(form,"账号 / 邮箱 / 手机号","",InputType.TYPE_CLASS_TEXT);
        EditText password=field(form,"密码（至少 8 字符）","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSaveEnabled(false);
        EditText code=field(form,"邮箱验证码（可选）","",InputType.TYPE_CLASS_NUMBER);
        code.setSaveEnabled(false);
        login.setSingleLine();
        login.setAutofillHints(android.view.View.AUTOFILL_HINT_USERNAME);
        password.setAutofillHints(android.view.View.AUTOFILL_HINT_PASSWORD);
        password.setSingleLine();
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            authenticate(false,endpoint,name,login,password,code);
            return true;
        });
        code.setVisibility(android.view.View.GONE);
        var actions = new LinearLayout(this);
        form.addView(actions);
        Button signIn=button(actions,"登录",()->authenticate(false,endpoint,name,login,password,code));
        Button register=button(actions,"注册",()->authenticate(true,endpoint,name,login,password,code));
        var mainSize = new LinearLayout.LayoutParams(0,dp(48),1);
        mainSize.setMarginEnd(dp(8));
        signIn.setLayoutParams(mainSize);
        signIn.setBackground(PhotoViews.roundedBackground(this,0xff4056e6,23));
        signIn.setTextColor(0xffffffff);
        register.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),1));
        register.setBackground(PhotoViews.roundedBackground(this,0xffedf0ff,23));
        register.setTextColor(0xff344cc2);
        button(form,"游客登录",()->{if(!sending)WelcomeActivity.enter(this);});
        Button methods = button(form,"邮箱验证与找回密码  ▾",()->{});
        methods.setOnClickListener(v->{
            methods.setVisibility(android.view.View.GONE);
            code.setVisibility(android.view.View.VISIBLE);
            button(form,"发送邮箱验证码",()->ChoiceSheet.show(this,"验证码用途",new String[]{"注册邮箱","验证码登录","重置密码"},-1,at->sendCode(endpoint,login,new String[]{"register","login","reset"}[at])));
            button(form,"使用邮箱验证码登录",()->emailAuth(endpoint,login,code,password,false));
            button(form,"重置密码",()->emailAuth(endpoint,login,code,password,true));
            label(form,"邮箱验证码需服务器配置 SMTP。手机号也可作为密码登录名。",12);
            code.requestFocus();
        });
    }
    /** 提交账号资料并处理服务返回的登录状态。 */
    private void authenticate(boolean register,EditText endpoint,EditText name,EditText login,EditText password,EditText code){
        if (sending) return;
        if (login.getText().toString().trim().isEmpty()) {
            login.setError("请填写登录账号，昵称只用于展示");
            login.requestFocus();
            return;
        }
        if (password.length() < 8) {
            password.setError("密码至少 8 个字符");
            password.requestFocus();
            return;
        }
        if (register && name.getText().toString().trim().isEmpty()) {
            name.setError("请填写昵称");
            name.requestFocus();
            return;
        }
        try{client.endpoint(endpoint.getText().toString());}catch(Exception error){status.setText(error.getMessage());return;}
        String user=login.getText().toString().trim(),secret=password.getText().toString(),display=name.getText().toString(),verification=code.getText().toString();
        sending=true;status.setText("正在连接账户…");
        run(()->{client.authenticate(register,user,secret,display,verification);return true;},ok->{sending=false;password.setText("");if(getIntent().getBooleanExtra("entry_login",false))WelcomeActivity.enter(this);else if(getIntent().getBooleanExtra("albums",false)){albums();finish();}
            else feed();},error->{
            sending=false;
            failed(error);
            if (!register && error instanceof IllegalArgumentException)
                password.setError("请核对账号栏与密码，并确认注册时使用的服务器地址");
        });
    }
    /** 校验并保存服务器地址，使登录和后续请求使用同一服务。 */
    private boolean configure(EditText endpoint){
        if(sending)return false;
        try{client.endpoint(endpoint.getText().toString());return true;}
        catch(Exception error){status.setText(error.getMessage());return false;}
    }
    /** 向服务申请本次邮箱验证使用的验证码。 */
    private void sendCode(EditText endpoint,EditText email,String purpose){
        if(!configure(endpoint))return;
        String address=email.getText().toString().trim();sending=true;status.setText("正在请求验证码…");
        run(()->{client.sendEmailCode(address,purpose);return true;},ok->{sending=false;status.setText("若邮箱符合条件，请查收验证码，60 秒后可重发");},error->{sending=false;failed(error);});
    }
    /** 按用户选择的邮箱操作提交验证码与账号信息。 */
    private void emailAuth(EditText endpoint,EditText email,EditText code,EditText password,boolean reset){
        if(!configure(endpoint))return;
        String address=email.getText().toString().trim(),verification=code.getText().toString(),secret=password.getText().toString();
        sending=true;status.setText("正在验证邮箱…");
        run(()->{if(reset)client.resetPassword(address,verification,secret);else client.emailLogin(address,verification);return true;},ok->{
            sending=false;code.setText("");password.setText("");
            if(reset)status.setText("密码已重置，请使用新密码登录");
            else if(getIntent().getBooleanExtra("entry_login",false))WelcomeActivity.enter(this);else feed();
        },error->{sending=false;failed(error);});
    }
    /** 确认用户意图后请求注销当前在线账号。此控件由页面状态主动恢复，关闭控件自己的重复恢复逻辑。 */
    private void deleteOnlineAccount(){
        EditText password=new EditText(this);password.setHint("输入当前账户密码");password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setSaveEnabled(false);
        new AlertDialog.Builder(this).setTitle("注销在线账户")
                .setMessage("此操作将永久删除服务器上的账户、动态、好友关系和互动记录。")
                .setView(password).setNegativeButton("取消",null).setPositiveButton("确认注销",(dialog,which)->{
                    String secret=password.getText().toString();enableActions(false);
                    run(()->{client.deleteAccount(secret);return true;},ok->WelcomeActivity.enter(this),error->{enableActions(true);failed(error);});
                }).show();
    }
    /** 处理请求失败并恢复可重试状态，向用户展示对应原因。 */
    private void failed(Exception error){
        status.setVisibility(android.view.View.VISIBLE);
        status.setText(error instanceof IllegalArgumentException?error.getMessage():"连接服务失败，请检查服务器地址和网络");
        if (!client.signedIn() && !getIntent().hasExtra("login")) {
            addActionIfAbsent("返回登录", this::login);
        }
    }
    /** 读取可选相册。 */
    private void albums() { openAlbum(0); }

    /** 根据共同相册标识跳转到相册内容。 */
    private void openAlbum(long id) {
        startActivity(new android.content.Intent(this, SharedAlbumActivity.class).putExtra("album_id", id));
    }
    /** 结合登录身份与当前子页面决定好友、账号和相册等菜单入口。 */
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
    // A nine-picture post must not occupy all workers used for replies, likes and navigation.
    private final java.util.concurrent.ExecutorService pictures =
            java.util.concurrent.Executors.newFixedThreadPool(2);

    /** 终止 pictures 的后续任务，防止页面销毁后继续分发结果。 */
    @Override protected void onDestroy() {
        generation++;
        pictures.shutdownNow();
        super.onDestroy();
    }

    /** 异步读取照片并绑定到目标图片控件。第一次仅读尺寸，第二次按算好的采样率分配像素内存。 */
    private void loadImage(ImageView image,long postId,int index,int token) {
        image.setContentDescription("动态照片 "+(index+1));
        image.setBackground(PhotoViews.roundedBackground(this,0xffeef0f6,12));
        image.setMinimumHeight(dp(72));
        pictures.execute(() -> {
            if (token != generation || !client.signedIn()) return;
            try {
                byte[] data = client.photo(postId,index);
                if (token != generation) return;
                var options = new android.graphics.BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,options);
                int edge = Math.max(options.outWidth,options.outHeight);
                options.inSampleSize = 1;
                while (edge/options.inSampleSize > 1600) options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                var bitmap = android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,options);
                if (bitmap == null) throw new java.io.IOException();
                runOnUiThread(() -> {
                    if (token != generation || isFinishing() || isDestroyed()) return;
                    image.setMinimumHeight(0);
                    image.setImageBitmap(bitmap);
                    image.setOnClickListener(null);
                    image.setClickable(false);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (token != generation || isFinishing() || isDestroyed()) return;
                    image.setContentDescription("图片加载失败，点按重试");
                    image.setImageResource(android.R.drawable.stat_notify_sync_noanim);
                    image.setOnClickListener(v -> {
                        image.setOnClickListener(null);
                        image.setImageDrawable(null);
                        loadImage(image,postId,index,token);
                    });
                });
            }
        });
    }

    /**
     * 按所选范围组装动态列表。
     * 通过 Intent 的 tab、online_feed、community_scope 传递这次操作所需参数。
     */
    private void feed() {
        if (!client.signedIn()) { login(); return; }
        startActivity(new android.content.Intent(this, com.memoframe.app.MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("tab",1).putExtra("online_feed",true).putExtra("community_scope",scope));
        finish();
    }

    /** 以当前会话的名字和编号显示账号资料，按当前身份列出资料维护和登录管理按钮。 */
    private void account() {
        LinearLayout form = screen(client.name(), "我的 ID  ·  "+client.id());
        navigation();
        button(form,"我的动态",()->{scope="mine";feed();});
        button(form,"好友与申请",this::friends);
        button(form,"共同回忆相册",this::albums);
        button(form,"互动通知",this::notifications);
    }

    /** 把互动后的帖子或删除标记送回列表，使返回时定位到对应卡片。 */
    private void returnPost(JSONObject post,boolean deleted) {
        setResult(RESULT_OK,new android.content.Intent().putExtra("post",post.toString()).putExtra("deleted",deleted));
    }

    /**
     * 将当前动态的图文和评论装入详情页，根据身份绑定操作，并把互动结果送回列表。
     * 通过 Intent 的 friends 传递这次操作所需参数。
     */
    private void detail(JSONObject post) {
        long id = post.optLong("id");
        String path = "/posts/" + id;
        LinearLayout list = screen(post.optString("name"),PhotoViews.formatPostTime(post.optLong("created")));
        int token = generation;
        status.setVisibility(android.view.View.GONE);
        // Keep the editor reachable even when a post has nine tall photos.
        ScrollView scroll = (ScrollView) panel.getParent();
        LinearLayout page = PhotoViews.column(this);
        body.removeView(scroll);
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(android.view.Gravity.CENTER_VERTICAL);
        composer.setPadding(0,dp(8),0,dp(8));
        page.addView(composer);
        content(page);
        EditText note = field(composer,"写评论…","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setMaxLines(3);
        note.setBackground(PhotoViews.roundedBackground(this,0xfff0f2f8,20));
        note.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        TextView send = PhotoViews.addAction(this,composer);
        send.setText("发送");
        send.setTextColor(0xffffffff);
        send.setBackground(PhotoViews.roundedBackground(this,0xff4056e6,21));
        var sendParams = new LinearLayout.LayoutParams(dp(72),dp(44));
        sendParams.leftMargin = dp(8);
        send.setLayoutParams(sendParams);
        if (!post.optString("body").isBlank()) label(list,post.optString("body"),17);
        for (int i=0;i<post.optInt("photo_count");i++) {
            ImageView image = PhotoViews.fullImage(this);
            var params = new LinearLayout.LayoutParams(-1,-2);
            params.bottomMargin = dp(10);
            list.addView(image,params);
            loadImage(image,id,i,token);
        }
        LinearLayout actions = new LinearLayout(this);
        list.addView(actions);
        TextView like = PhotoViews.addPostAction(actions);
        TextView reply = PhotoViews.addPostAction(actions);
        Runnable metrics = () -> {
            boolean liked = post.optBoolean("liked");
            PhotoViews.bindPostAction(like, "喜欢  "+post.optInt("likes"),
                    liked ? com.memoframe.app.R.drawable.ic_hearted : com.memoframe.app.R.drawable.ic_heart,
                    liked ? 0xffda4564 : 0xff424963);
            reply.setText("评论  "+post.optInt("comments"));
        };
        metrics.run();
        like.setOnClickListener(v -> {
            boolean desired = !post.optBoolean("liked");
            like.setEnabled(false);
            run(() -> client.request("POST",path+"/like",new JSONObject().put("liked",desired)), ok -> {
                OnlineFeedAdapter.setLiked(post,desired);
                metrics.run();
                like.setEnabled(true);
                returnPost(post,false);
            },error->{like.setEnabled(true);failed(error);});
        });
        LinearLayout history = PhotoViews.column(this);
        list.addView(history);
        LinearLayout comments = PhotoViews.column(this);
        list.addView(comments);
        TextView empty = label(history,"正在读取评论…",14);
        run(() -> client.request("GET",path+"/comments",null).getJSONArray("items"), rows -> {
            if (token!=generation) return;
            empty.setText("还没有评论");
            if (rows.length()>0 || comments.getChildCount()>0) empty.setVisibility(android.view.View.GONE);
            for (int i=0; i<rows.length(); i++) {
                var row = rows.optJSONObject(i);
                label(history,row.optString("name")+"  ·  "+row.optString("body"),14);
            }
        }, error -> empty.setText("评论读取失败，重新打开后重试"));
        Runnable focus = () -> {
            note.requestFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(note,0);
        };
        reply.setOnClickListener(v -> {scroll.fullScroll(android.view.View.FOCUS_DOWN);focus.run();});
        if (getIntent().getBooleanExtra("comment",false)) note.post(focus);
        send.setOnClickListener(v -> {
            String message = note.getText().toString().trim();
            if (message.isEmpty()) { note.setError("写点内容再发送");return; }
            send.setEnabled(false);
            note.setEnabled(false);
            send.setText("发送中");
            run(() -> client.request("POST",path+"/comments",new JSONObject().put("body",message)), ok -> {
                send.setEnabled(true);
                send.setText("发送");
                note.setEnabled(true);
                note.setText("");
                note.clearFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(note.getWindowToken(),0);
                android.widget.Toast.makeText(this,"评论已发送",android.widget.Toast.LENGTH_SHORT).show();
                empty.setVisibility(android.view.View.GONE);
                label(comments,client.name()+"  ·  "+message,14);
                try { post.put("comments",post.optInt("comments")+1); }
                catch (org.json.JSONException impossible) {throw new IllegalStateException(impossible);}
                metrics.run();
                returnPost(post,false);
                scroll.post(() -> scroll.scrollTo(0,list.getBottom()));
            },error -> {
                send.setEnabled(true);
                send.setText("发送");
                note.setEnabled(true);
                note.setError(error instanceof IllegalArgumentException ? error.getMessage() : "发送失败，请重试");
            });
        });
        if (client.id().equals(post.optString("author"))) action("删除动态",()->new AlertDialog.Builder(this)
                .setTitle("删除自己的动态？").setNegativeButton("取消",null)
                .setPositiveButton("删除",(d,w)->run(()->client.request("DELETE",path,null),ok->{
                    returnPost(post,true);
                    finish();
                },this::failed)).show());
        else action("好友与申请", () -> startActivity(new android.content.Intent(this, OnlineCommunityActivity.class).putExtra("friends",true)));
    }
    /** 收集正文和所选照片，确认可见范围后发布到在线社群。通过 Intent 的 published 传递这次操作所需参数。 */
    private void compose(){
        if(!client.signedIn()){login();return;}
        LinearLayout form=screen("发布动态","选择可见范围，所选照片将上传至服务器。");action("返回社群",this::finish);chosen.clear();String key=java.util.UUID.randomUUID().toString();
        EditText body=field(form,"写下今天的故事…","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);body.setMinLines(4);
        Spinner visibility=new Spinner(this);visibility.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"公开","好友可见","仅自己"}));form.addView(visibility);
        TextView count=label(form,"已选 0 张照片",14);
        button(form,"选择照片（最多 9 张）",()->run(()->{stores.index.photos(new android.os.CancellationSignal());return stores.memories.selectable();},photos->EventDialogs.photos(this,"选择要分享的照片",photos,1,9,selection->{chosen.clear();chosen.addAll(selection);count.setText("已选 "+chosen.size()+" 张照片");}),this::failed));
        button(form,"确认发布",()->{
            if (body.getText().toString().isBlank() && chosen.isEmpty()) {body.setError("写点内容或选一张照片");return;}
            if(sending)return;String text=body.getText().toString().trim();String selected=new String[]{"PUBLIC","FRIENDS","PRIVATE"}[visibility.getSelectedItemPosition()];List<Photo> images=List.copyOf(chosen);
            sending=true;status.setText("正在准备并上传选中的照片…");
            run(()->{
                JSONArray data = CommunityClient.encodePhotos(this, images);
                return client.request("POST","/posts",new JSONObject().put("body",text).put("visibility",selected).put("photos",data).put("key",key));
            },ok->{sending=false;setResult(RESULT_OK,new android.content.Intent().putExtra("published",true));finish();},error->{sending=false;failed(error);});
        });
    }
    /** 按关系状态展示账号搜索、待处理请求和已经建立的好友关系。输入无效时在编辑框标明原因并提前结束本次提交。 */
    private void friends() {
        LinearLayout list = screen("好友与申请", "我的 ID · "+client.id());
        navigation();
        int token = generation;
        LinearLayout invitation = PhotoViews.column(this);
        invitation.setPadding(dp(14),dp(12),dp(14),dp(12));
        invitation.setBackground(PhotoViews.roundedBackground(this,0xffedf1ff,18));
        list.addView(invitation);
        var heading = new LinearLayout(this);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        invitation.addView(heading);
        TextView title = label(heading,"添加好友",18);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        TextView copy = PhotoViews.addAction(this,heading);
        copy.setText("复制我的 ID");
        copy.setTextSize(14);
        copy.setTextColor(0xff364dc4);
        copy.setLayoutParams(new LinearLayout.LayoutParams(dp(108),dp(44)));
        copy.setOnClickListener(v -> {
            var clipboard = getSystemService(android.content.ClipboardManager.class);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MemoFrame ID",client.id()));
            status.setText("已复制我的 ID");
        });
        var row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        invitation.addView(row);
        EditText peer = field(row,"粘贴对方的 ID","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        peer.setSingleLine();
        peer.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        TextView send = PhotoViews.addAction(this,row);
        send.setText("发送申请");
        send.setTextSize(14);
        send.setTextColor(0xffffffff);
        send.setBackground(PhotoViews.roundedBackground(this,0xff4056e6,21));
        send.setLayoutParams(new LinearLayout.LayoutParams(dp(88),dp(44)));
        send.setOnClickListener(v -> {
            String id = peer.getText().toString().trim();
            if (id.isEmpty()) { peer.setError("请填写好友 ID");return; }
            if (id.equals(client.id())) { peer.setError("这是你自己的 ID");return; }
            requestFriend(id,"request");
        });
        TextView hint = label(list,"正在获取好友列表…",14);
        run(() -> client.request("GET","/friends",null).getJSONArray("items"), items -> {
            if (token != generation) return;
            hint.setText(items.length()==0 ? "把 ID 发给朋友，对方申请后在此接受。" : "");
            if (items.length()>0) hint.setVisibility(android.view.View.GONE);
            // Incoming requests come before existing friends, even with a long address book.
            for (String group : new String[]{"收到的申请","已发送","我的好友","已屏蔽"}) {
                int count = 0;
                LinearLayout section = PhotoViews.column(this);
                for (int i=0;i<items.length();i++) {
                    JSONObject item = items.optJSONObject(i);
                    boolean outgoing = client.id().equals(item.optString("sender"));
                    String id = outgoing ? item.optString("receiver") : item.optString("sender");
                    boolean blocked = "BLOCKED".equals(item.optString("status"));
                    boolean accepted = "ACCEPTED".equals(item.optString("status"));
                    String category = blocked ? "已屏蔽" : accepted ? "我的好友" : outgoing ? "已发送" : "收到的申请";
                    if (!group.equals(category)) continue;
                    count++;
                    String name = item.optString("name");
                    LinearLayout person = new LinearLayout(this);
                    person.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    person.setPadding(0,dp(4),0,dp(4));
                    section.addView(person);
                    var who = label(person,name,16);
                    who.setMaxLines(2);
                    who.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    who.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                    if (!accepted && !blocked && !outgoing)
                        friendControl(person,"接受",true,()->requestFriend(id,"accept"));
                    if (accepted) {
                        friendControl(person,"管理",false,()->ChoiceSheet.show(this,name,new String[]{"复制好友 ID","解除好友","屏蔽"},-1,at->{
                            if (at==0) {
                                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                                        android.content.ClipData.newPlainText("MemoFrame ID",id));
                                status.setText("已复制好友 ID");
                                return;
                            }
                            String action = at==1 ? "解除好友" : "屏蔽";
                            new AlertDialog.Builder(this).setTitle("确认"+action+" · "+name+"？")
                                    .setMessage("双方共同相册的成员权限也会移除。")
                                    .setNegativeButton("取消",null)
                                    .setPositiveButton("确认",(d,w)->requestFriend(id,at==1?"remove":"block")).show();
                        }));
                    } else friendControl(person,blocked?"解除屏蔽":outgoing?"撤回":"拒绝",false,
                            () -> requestFriend(id,blocked?"unblock":"remove"));
                }
                if (count>0) {
                    var headingText = label(list,group+"   "+count,14);
                    headingText.setTextColor(0xff636987);
                    headingText.setPadding(dp(4),dp(16),0,dp(4));
                    list.addView(section);
                }
            }
        },error -> { hint.setText("读取失败，点此重试");hint.setOnClickListener(v->friends());failed(error); });
    }

    /** 根据当前好友关系决定可对目标用户执行的操作。 */
    private void friendControl(LinearLayout parent,String name,boolean primary,Runnable click) {
        TextView item = PhotoViews.addAction(this,parent);
        item.setText(name);
        item.setTextSize(14);
        item.setTextColor(primary ? 0xffffffff : 0xff394464);
        item.setBackground(PhotoViews.roundedBackground(this,primary ? 0xff4056e6 : 0xffeef0f8,20));
        var params = new LinearLayout.LayoutParams(-2,dp(44));
        params.setMarginStart(dp(6));
        item.setLayoutParams(params);
        item.setPadding(dp(15),0,dp(15),0);
        item.setOnClickListener(v->click.run());
    }
    /** 按目标身份提交申请，成功后重读关系状态，避免继续显示可重复提交的邀请入口。 */
    private void requestFriend(String id,String action){
        if(sending)return;sending=true;run(()->client.request("POST","/friends",new JSONObject().put("id",id.trim()).put("action",action)),ok->{sending=false;setResult(RESULT_OK,new android.content.Intent().putExtra("friends_changed",true));friends();},error->{sending=false;failed(error);});
    }
    /** 根据通知携带的帖子标识进入对应互动内容。通过 Intent 的 post 传递这次操作所需参数。 */
    private void openInteraction(long id) {
        if (id <= 0 || id == Long.MAX_VALUE) return;
        int token = ++generation;
        status.setText("正在打开动态…");
        run(() -> client.request("GET", "/posts?scope=mine&before="+(id+1),null)
                .getJSONArray("items").optJSONObject(0), item -> {
            if (token != generation) return;
            if (item == null || item.optLong("id") != id) {
                status.setText("动态已删除或暂时不可见");
                return;
            }
            status.setText("好友、相册与动态互动");
            startActivity(new android.content.Intent(this,OnlineCommunityActivity.class)
                    .putExtra("post",item.toString()));
        }, error -> { if (token == generation) failed(error); });
    }

    /** 获取在线通知并为每条记录绑定打开入口。 */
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
                else if (row.optLong("post_id")>0) notice.setOnClickListener(v -> openInteraction(row.optLong("post_id")));
            }
        },this::failed);
    }
}
