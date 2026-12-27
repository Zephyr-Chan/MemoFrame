package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.memoframe.app.media.Photo;

/** 展示本机社群名片，读取并保存头像与昵称。
 * Editable local profile. Contact fields are not login credentials or verified identifiers. */
public final class AccountActivity extends ToolActivity {
    private Photo avatar;
    /** 绑定头像、昵称和资料编辑。短按与长按分别绑定，查看内容和管理操作共用同一张卡片。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);title("账户资料");status.setText("本机账户资料 · 在线账户可在右上角菜单管理");
        action("在线登录与注册",()->startActivity(new android.content.Intent(this,OnlineCommunityActivity.class)));
        run(()->stores.social.account(),account->{
            avatar=account.avatar();
            LinearLayout form=PhotoViews.column(this);form.setPadding(12,12,12,12);
            ScrollView scroll=new ScrollView(this);scroll.addView(form);content(scroll);
            android.widget.ImageView image=new android.widget.ImageView(this);image.setImageResource(com.memoframe.app.R.drawable.ic_profile);
            image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            image.setBackground(PhotoViews.roundedBackground(this,0xffe3dfef,32));image.setClipToOutline(true);
            form.addView(image,new LinearLayout.LayoutParams(PhotoViews.dp(this,64),PhotoViews.dp(this,64)));
            if(avatar!=null)PhotoGrid.show(image,avatar);
            var caption=PhotoViews.text(this,"点击选择头像 · 长按移除",12,getColor(com.memoframe.app.R.color.muted));form.addView(caption);
            image.setContentDescription("选择头像");image.setOnClickListener(v->run(()->stores.memories.selectable(),photos->
                    EventDialogs.photos(this,"选择头像",photos,1,chosen->{avatar=chosen.get(0);PhotoGrid.show(image,avatar);})));
            image.setOnLongClickListener(v->{avatar=null;com.bumptech.glide.Glide.with(image).clear(image);image.setImageResource(com.memoframe.app.R.drawable.ic_profile);return true;});
            EditText name=field(form,"昵称",account.name(),40),bio=field(form,"简介",account.bio(),200);
            EditText email=field(form,"邮箱（未验证）",account.email(),120),phone=field(form,"手机号（未验证）",account.phone(),30);
            email.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);phone.setInputType(InputType.TYPE_CLASS_PHONE);
            form.addView(PhotoViews.text(this,"邮箱和手机号仅作为本机资料保存，不会发送验证码。社群卡片不会展示这些联系方式。",12,getColor(com.memoframe.app.R.color.muted)));
            action("保存资料",()->{
                enableActions(false);String n=name.getText().toString(),b=bio.getText().toString(),e=email.getText().toString(),p=phone.getText().toString();Photo photo=avatar;
                run(()->{stores.social.profile(n,b,e,p,photo);return true;},ok->{enableActions(true);status.setText("资料已保存，自己的动态将使用新的昵称和头像。");},
                        error->{enableActions(true);status.setText(errorMessage(error));});
            });
        });
    }
    /** 为用户输入创建带提示的编辑框。 */
    private EditText field(LinearLayout form,String hint,String value,int max) {
        EditText input=new EditText(this);input.setHint(hint);input.setText(value);input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        form.addView(input,new LinearLayout.LayoutParams(-1,PhotoViews.dp(this,62)));return input;
    }
}
