package com.memoframe.app.ai;

import android.content.Context;
import com.memoframe.app.data.KeystoreText;

/** 读取模型地址与调用参数，供配置页和请求端共用。
 * Runtime credentials are encrypted with an Android Keystore key, never compiled into the app. */
public final class ModelScopeSettings {
    public static final String RECOMMENDED_MODEL="Qwen/Qwen3.8-Flash-Next";
    private static final String ALIAS="memoframe-modelscope";
    private final android.content.SharedPreferences prefs;
    /** 初始化 ModelScopeSettings，将上下文保存在实例中。 */
    public ModelScopeSettings(Context context){prefs=context.getSharedPreferences("ai_connection",Context.MODE_PRIVATE);}
    /** 检查本机是否已有调用凭据。 */
    public boolean hasToken(){return prefs.contains("token");}
    /** 读取当前模型名称。 */
    public String model(){
        String saved=prefs.getString("model","");
        return saved.isBlank()?RECOMMENDED_MODEL:saved;
    }
    /** 检查模型标识是否有效，再保存用户的模型选项与本机加密后的访问配置。 */
    public void save(String token,String model)throws Exception{
        if(model==null||model.length()>160)throw new IllegalArgumentException("模型 ID 超出长度限制");
        if(!token.isBlank()){
            String sealed = KeystoreText.seal(ALIAS, token.trim());
            prefs.edit().putString("token",sealed).apply();
        }
        if(!hasToken())throw new IllegalArgumentException("请填写访问凭据");
        prefs.edit().putString("model",model.trim()).apply();
    }
    /** 读取当前服务凭据。 */
    public String token()throws Exception{
        String value=prefs.getString("token","");if(value.isBlank())throw new IllegalArgumentException("尚未配置 AI 凭据");
        return KeystoreText.open(ALIAS, value);
    }
    /** 清除当前模块的偏好文件，后续读取时回到初始配置，具体执行交给 edit。 */
    public void clear(){prefs.edit().clear().apply();}
}
