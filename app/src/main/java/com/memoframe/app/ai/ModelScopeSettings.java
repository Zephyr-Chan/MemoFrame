package com.memoframe.app.ai;

import android.content.Context;
import com.memoframe.app.data.KeystoreText;

/** Runtime credentials are encrypted with an Android Keystore key, never compiled into the app. */
public final class ModelScopeSettings {
    public static final String RECOMMENDED_MODEL="Qwen/Qwen3.8-Flash-Next";
    private static final String ALIAS="memoframe-modelscope";
    private final android.content.SharedPreferences prefs;
    public ModelScopeSettings(Context context){prefs=context.getSharedPreferences("ai_connection",Context.MODE_PRIVATE);}
    public boolean hasToken(){return prefs.contains("token");}
    public String model(){
        String saved=prefs.getString("model","");
        return saved.isBlank()?RECOMMENDED_MODEL:saved;
    }
    public void save(String token,String model)throws Exception{
        if(model==null||model.length()>160)throw new IllegalArgumentException("模型 ID 超出长度限制");
        if(!token.isBlank()){
            String sealed = KeystoreText.seal(ALIAS, token.trim());
            prefs.edit().putString("token",sealed).apply();
        }
        if(!hasToken())throw new IllegalArgumentException("请填写访问凭据");
        prefs.edit().putString("model",model.trim()).apply();
    }
    public String token()throws Exception{
        String value=prefs.getString("token","");if(value.isBlank())throw new IllegalArgumentException("尚未配置 AI 凭据");
        return KeystoreText.open(ALIAS, value);
    }
    public void clear(){prefs.edit().clear().apply();}
}
