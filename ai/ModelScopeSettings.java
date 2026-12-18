package com.memoframe.app.ai;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Runtime credentials are encrypted with an Android Keystore key, never compiled into the app. */
public final class ModelScopeSettings {
    private static final String ALIAS="memoframe-modelscope";
    private final android.content.SharedPreferences prefs;
    public ModelScopeSettings(Context context){prefs=context.getSharedPreferences("ai_connection",Context.MODE_PRIVATE);}
    private SecretKey key()throws Exception{
        var store=java.security.KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return generator.generateKey();
    }
    public boolean hasToken(){return prefs.contains("token");}
    public String model(){return prefs.getString("model","");}
    public void save(String token,String model)throws Exception{
        if(model==null||model.length()>160)throw new IllegalArgumentException("模型 ID 超出长度限制");
        if(!token.isBlank()){
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
            String sealed=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(token.trim().getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
            prefs.edit().putString("token",sealed).apply();
        }
        if(!hasToken())throw new IllegalArgumentException("请填写访问凭据");
        prefs.edit().putString("model",model.trim()).apply();
    }
    public String token()throws Exception{
        String value=prefs.getString("token","");if(value.isBlank())throw new IllegalArgumentException("尚未配置 AI 凭据");
        String[] parts=value.split(":",2);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    public void clear(){prefs.edit().clear().apply();}
}
