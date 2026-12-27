package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.memoframe.app.ai.ModelScopeClient;
import com.memoframe.app.ai.ModelScopeSettings;

/** 编辑读图服务配置，把用户设置提交给本机配置层。 */
public final class ModelScopeSettingsActivity extends ToolActivity {
    private EditText token,model;
    private ModelScopeSettings settings;
    private CancellationSignal request;
    /** 绑定读图配置与模型测试按钮。具体入口见 perform。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);title("AI 连接 · ModelScope");settings=new ModelScopeSettings(this);
        status.setText("本机凭据加密保存。模型在目录中可见，不代表当前有可用推理提供方。");
        ScrollView scroll=new ScrollView(this);LinearLayout form=PhotoViews.column(this);form.setPadding(16,12,16,12);scroll.addView(form);content(scroll);
        form.addView(PhotoViews.text(this,ModelScopeClient.BASE,13,0xff70776d));
        form.addView(PhotoViews.text(this,"推荐 · Qwen3.8-Flash-Next（已成功进行图文理解）",14,0xff4d6455));
        token=new EditText(this);token.setHint(settings.hasToken()?"已保存凭据，留空保留":"ModelScope Token");
        token.setSingleLine(true);token.setSaveEnabled(false);token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(token,new LinearLayout.LayoutParams(-1,PhotoViews.dp(this,64)));
        model=new EditText(this);model.setHint("视觉模型 ID · 可先读取目录");model.setSingleLine(true);model.setText(settings.model());
        form.addView(model,new LinearLayout.LayoutParams(-1,PhotoViews.dp(this,64)));
        form.addView(PhotoViews.text(this,"演示测试仅发送内置海岸图片。相册照片只在你点击云端解读时发送，先转成不含原始 EXIF 的缩略图。",13,0xff70776d));
        action("使用实测推荐模型",()->{model.setText(ModelScopeSettings.RECOMMENDED_MODEL);status.setText("已选择 Qwen3.8-Flash-Next，点击演示图测试连接");});
        action("保存连接",()->perform(0));action("读取可用模型目录",()->perform(1));action("用演示图测试连接",()->perform(2));
        action("清除本机凭据",()->{settings.clear();token.setText("");model.setText("");status.setText("本机 AI 连接已清除");});
    }
    private record Result(java.util.List<String> models,String text){}
    /** 读取用户刚输入的模型配置，根据本次是保存还是连通性测试决定后续动作。 */
    private void perform(int mode){
        String secret=token.getText().toString(),id=model.getText().toString().trim();request=new CancellationSignal();CancellationSignal active=request;
        enableActions(false);status.setText(mode==1?"正在读取模型目录…":mode==2?"正在测试内置演示图…":"正在保存…");
        run(()->{
            settings.save(secret,id);ModelScopeClient client=new ModelScopeClient(this);
            if(mode==1)return new Result(client.models(active),"");
            if(mode==2)return new Result(java.util.List.of(),ModelScopeClient.readable(client.testDemo(active)));
            return new Result(java.util.List.of(),"连接已保存；尚未验证推理是否可用");
        },result->{
            enableActions(true);token.setText("");
            if(mode==1){
                if(result.models().isEmpty()){status.setText("服务没有返回模型");return;}
                ChoiceSheet.show(this,"模型目录 · 选择后仍需测试",result.models().toArray(new String[0]),-1,at->{
                    model.setText(result.models().get(at));status.setText("已选择模型，请保存并测试演示图");
                });
                status.setText("目录读取成功，共 "+result.models().size()+" 个模型；需要选择支持图片的模型");
            }else status.setText(result.text());
        },error->{enableActions(true);token.setText("");status.setText(errorMessage(error));});
    }
    /** 离开设置页时处理本次模型配置页面的临时状态。 */
    @Override protected void onPause(){if(request!=null)request.cancel();super.onPause();}
}
