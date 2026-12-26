package com.memoframe.app.social;

import android.content.Context;
import android.content.SharedPreferences;
import com.memoframe.app.data.KeystoreText;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.json.JSONArray;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import java.util.List;

public final class CommunityClient {
    private final SharedPreferences preferences;
    private static final String ALIAS="memoframe-community-session";
    public CommunityClient(Context context){preferences=context.getSharedPreferences("online_community",Context.MODE_PRIVATE);}
    public String endpoint(){return preferences.getString("endpoint", "");}
    public boolean signedIn(){return preferences.contains("session");}
    public String id(){return preferences.getString("id","");}
    public String name(){return preferences.getString("name","");}
    private static String validateEndpoint(String raw) {
        URI uri=URI.create(raw.trim());
        boolean test="http".equals(uri.getScheme()) && ("10.0.2.2".equals(uri.getHost())||"127.0.0.1".equals(uri.getHost()));
        if ((!"https".equals(uri.getScheme())&&!test)||uri.getHost()==null||uri.getUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null)
            throw new IllegalArgumentException("请输入 HTTPS 服务地址；开发模拟器可使用 http://10.0.2.2:8765");
        String value=raw.trim().replaceAll("/+$", "");
        return value;
    }

    /** Probe a candidate address without changing the saved account or sending its session. */
    public static boolean checkHealth(String raw) throws Exception {
        var url = URI.create(validateEndpoint(raw) + "/v1/health").toURL();
        var connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(4500);
        connection.setReadTimeout(4500);
        try {
            if (connection.getResponseCode() != 200) return false;
            try (var input = connection.getInputStream()) {
                var bytes = new byte[1024];
                int offset = 0;
                for (int n; offset < bytes.length && (n = input.read(bytes, offset, bytes.length - offset)) > 0;) {
                    offset += n;
                }
                return offset < bytes.length && new JSONObject(new String(bytes, 0, offset, StandardCharsets.UTF_8)).optBoolean("ok");
            }
        } finally {
            connection.disconnect();
        }
    }

    public void endpoint(String raw) {
        String value = validateEndpoint(raw);
        if(!value.equals(endpoint()))preferences.edit().clear().putString("endpoint",value).apply();
    }
    public void authenticate(boolean register,String login,String password,String name)throws Exception{
        authenticate(register,login,password,name,"");
    }
    public void authenticate(boolean register,String login,String password,String name,String code)throws Exception{
        JSONObject result=request("POST",register?"/register":"/login",new JSONObject().put("login",login).put("password",password).put("name",name).put("code",code));
        saveSession(result);
    }
    public void sendEmailCode(String email,String purpose)throws Exception{
        request("POST","/auth/email-code",new JSONObject().put("login",email).put("purpose",purpose));
    }
    public void emailLogin(String email,String code)throws Exception{
        saveSession(request("POST","/auth/email-login",new JSONObject().put("login",email).put("code",code)));
    }
    public void resetPassword(String email,String code,String password)throws Exception{
        request("POST","/auth/reset-password",new JSONObject().put("login",email).put("code",code).put("password",password));
    }
    public void refreshSession()throws Exception{
        saveSession(request("POST","/session/refresh",new JSONObject()));
    }
    public void deleteAccount(String password)throws Exception{
        request("POST","/me/delete",new JSONObject().put("password",password));clearSession();
    }
    private void saveSession(JSONObject result)throws Exception{
        String sealed = KeystoreText.seal(ALIAS, result.getString("token"));
        preferences.edit().putString("session",sealed).putString("id",result.getString("id")).putString("name",result.getString("name")).apply();
    }
    public void logout()throws Exception {request("POST","/logout",new JSONObject());clearSession();}
    public void clearSession(){preferences.edit().remove("session").remove("id").remove("name").apply();}
    /** Upload only recompressed copies of the explicit selection, in display order. */
    public static JSONArray encodePhotos(Context context, List<Photo> selected) throws IOException {
        JSONArray photos = new JSONArray();
        for (Photo photo : selected) {
            var bitmap = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 1024);
            try (var bytes = new java.io.ByteArrayOutputStream()) {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bytes);
                photos.put(android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP));
            } finally {
                bitmap.recycle();
            }
        }
        return photos;
    }

    public JSONObject request(String method,String path,JSONObject data)throws Exception{
        return new JSONObject(new String(fetch(method,path,data,12_000_000),StandardCharsets.UTF_8));
    }
    public byte[] albumPhoto(long album,long image)throws Exception{
        return fetch("GET","/albums/"+album+"/photos/"+image,null,1_500_000);
    }
    public byte[] photo(long id,int position)throws Exception{return fetch("GET","/posts/"+id+"/photo/"+position,null,1_500_000);}
    private byte[] fetch(String method,String path,JSONObject payload,int limit)throws Exception{
        if(endpoint().isEmpty())throw new IllegalArgumentException("请配置社群服务器地址");
        HttpURLConnection connection=(HttpURLConnection)URI.create(endpoint()+"/v1"+path).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(8000);connection.setReadTimeout(15000);
        connection.setRequestMethod(method);
        if(signedIn())connection.setRequestProperty("Authorization","Bearer "+KeystoreText.open(ALIAS, preferences.getString("session", "")));
        try {
            if(payload!=null&&!"DELETE".equals(method)){byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8);connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json; charset=utf-8");connection.setFixedLengthStreamingMode(bytes.length);try(var out=connection.getOutputStream()){out.write(bytes);}}
            int code=connection.getResponseCode();
            try(var input=code>=200&&code<300?connection.getInputStream():connection.getErrorStream()){
                if(input==null)throw new IOException("服务没有响应");
                // Stop exactly at Content-Length. Some Android providers throw on a further EOF read.
                long declared=connection.getContentLengthLong();
                if(declared>limit)throw new IOException("响应过大");
                var bytes=new java.io.ByteArrayOutputStream();
                byte[] chunk=new byte[16*1024];
                while(declared<0||bytes.size()<declared){
                    int want=declared<0?chunk.length:(int)Math.min(chunk.length,declared-bytes.size());
                    int received=input.read(chunk,0,want);
                    if(received<0)break;
                    if(bytes.size()+received>limit)throw new IOException("响应过大");
                    bytes.write(chunk,0,received);
                }
                if(declared>=0&&bytes.size()!=declared)throw new IOException("响应不完整");
                byte[] result=bytes.toByteArray();
                if(code>=200&&code<300)return result;
                if(code==401 && !path.equals("/login") && !path.startsWith("/auth/"))clearSession();
                throw new IllegalArgumentException(new JSONObject(new String(result,StandardCharsets.UTF_8)).optString("error","服务器错误 "+code));
            }
        }finally{connection.disconnect();}
    }
}
