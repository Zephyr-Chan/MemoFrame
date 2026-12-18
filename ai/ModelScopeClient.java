package com.memoframe.app.ai;

import android.content.Context;
import android.content.ContentValues;
import android.os.CancellationSignal;
import android.util.Base64;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native Java OpenAI-compatible transport, fixed to the official HTTPS host. No automatic uploads. */
public final class ModelScopeClient {
    public static final String BASE="https://api-inference.modelscope.cn/v1";
    private static final int PROMPT_VERSION=1;
    private final Context context;
    private final ModelScopeSettings settings;
    public ModelScopeClient(Context context){this.context=context.getApplicationContext();settings=new ModelScopeSettings(context);}
    private JSONObject request(String path,JSONObject body,CancellationSignal cancel)throws Exception{
        cancel.throwIfCanceled();String token=settings.token();
        HttpURLConnection connection=(HttpURLConnection)new URL(BASE+path).openConnection();
        connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15_000);connection.setReadTimeout(45_000);
        connection.setRequestProperty("Authorization","Bearer "+token);connection.setRequestProperty("Content-Type","application/json");
        cancel.setOnCancelListener(connection::disconnect);
        try{
            if(body!=null){connection.setRequestMethod("POST");connection.setDoOutput(true);byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);try(var output=connection.getOutputStream()){output.write(bytes);}}
            int status=connection.getResponseCode();cancel.throwIfCanceled();
            if(status==401||status==403)throw new IllegalArgumentException("AI 凭据无效、已过期或模型权限不足，请更新连接设置");
            if(status==429)throw new IllegalArgumentException("AI 服务限流或额度不足，请稍后再试");
            if(status==400)throw new IllegalArgumentException("AI 服务拒绝请求，模型可能没有可用提供方或不支持图片；请更换模型后测试");
            if(status<200||status>=300)throw new IllegalArgumentException("AI 服务暂不可用（HTTP "+status+"）");
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            try(var input=connection.getInputStream()){
                byte[] chunk=new byte[4096];int count;while((count=input.read(chunk))!=-1){cancel.throwIfCanceled();buffer.write(chunk,0,count);if(buffer.size()>1_000_000)throw new IllegalArgumentException("AI 响应过长");}
            }
            try{return new JSONObject(new String(buffer.toByteArray(),StandardCharsets.UTF_8));}
            catch(org.json.JSONException invalid){throw new IllegalArgumentException("AI 服务返回了无法解析的响应");}
        }catch(java.io.IOException network){
            cancel.throwIfCanceled();throw new IllegalArgumentException(network instanceof java.net.SocketTimeoutException?"AI 请求超时，请稍后重试":"无法连接 ModelScope，请检查网络或稍后重试");
        }finally{cancel.setOnCancelListener(null);connection.disconnect();}
    }
    public List<String> models(CancellationSignal cancel)throws Exception{
        JSONArray data=request("/models",null,cancel).getJSONArray("data");List<String> ids=new ArrayList<>();
        for(int i=0;i<data.length();i++)ids.add(data.getJSONObject(i).getString("id"));return ids;
    }
    private JSONObject vision(byte[] jpeg,CancellationSignal cancel)throws Exception{
        if(settings.model().isBlank())throw new IllegalArgumentException("请先选择视觉模型");
        String prompt="你是摄影编辑。仅根据可见画面返回JSON对象：caption（中文，最多100字）、title_candidates（最多3个短标题）、composition_notes（最多2条有依据的构图观察与建议）、cover_style（EDITORIAL、OVERLAY、PLATE之一）。不要编造地点或经历，不把居中、暗调一律视为缺点。不确定可不建议。不要Markdown。";
        JSONArray parts=new JSONArray().put(new JSONObject().put("type","text").put("text",prompt))
                .put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url","data:image/jpeg;base64,"+Base64.encodeToString(jpeg,Base64.NO_WRAP))));
        JSONObject body=new JSONObject().put("model",settings.model()).put("max_tokens",600).put("temperature",.2).put("enable_thinking",false)
                .put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content",parts)));
        String value=request("/chat/completions",body,cancel).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
        int start=value.indexOf('{'),end=value.lastIndexOf('}');
        if(start<0||end<start)throw new IllegalArgumentException("模型没有返回可解析的图文结果，请重试或更换模型");
        JSONObject result=new JSONObject(value.substring(start,end+1));
        if(result.optString("caption","").isBlank())throw new IllegalArgumentException("模型未返回图像描述，请更换模型后重试");
        String style=result.optString("cover_style","");
        if(!List.of("EDITORIAL","OVERLAY","PLATE").contains(style))result.put("cover_style","");
        if(result.optString("caption","").length()>1000)throw new IllegalArgumentException("模型描述超出长度限制");
        return result;
    }
    public JSONObject testDemo(CancellationSignal cancel)throws Exception{
        try(var input=context.getAssets().open("demo/coast.jpg")){
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int length;
            while((length=input.read(chunk))!=-1)buffer.write(chunk,0,length);return vision(buffer.toByteArray(),cancel);
        }
    }
    public JSONObject analyze(Photo photo,CancellationSignal cancel)throws Exception{
        Stores stores=Stores.get(context);var sql=stores.db.getWritableDatabase();String model=settings.model();
        // Re-check exclusion eligibility immediately before reading image bytes, including old selections.
        var allowed=stores.media.read("SELECT a.* FROM media_asset a WHERE a.id=? AND "+com.memoframe.app.media.MediaLibrary.VISIBLE,""+photo.id());
        if(allowed.isEmpty())throw new IllegalArgumentException("该照片已被排除或访问权限已改变");
        try(var c=sql.rawQuery("SELECT result_json FROM ai_photo_analysis WHERE asset_id=? AND source_modified=? AND source_size=? AND model_id=? AND prompt_version=?",
                new String[]{""+photo.id(),""+photo.modified(),""+photo.size(),model,""+PROMPT_VERSION})){
            if(c.moveToFirst())return new JSONObject(c.getString(0));
        }
        var image=PhotoBitmaps.decode(context.getContentResolver(),photo.uri(context.getFilesDir()),1024);byte[] jpeg;
        try{ByteArrayOutputStream output=new ByteArrayOutputStream();image.compress(android.graphics.Bitmap.CompressFormat.JPEG,80,output);jpeg=output.toByteArray();}
        finally{image.recycle();}
        JSONObject result=vision(jpeg,cancel);cancel.throwIfCanceled();ContentValues row=new ContentValues();
        row.put("asset_id",photo.id());row.put("source_modified",photo.modified());row.put("source_size",photo.size());row.put("model_id",model);
        row.put("prompt_version",PROMPT_VERSION);row.put("result_json",result.toString());row.put("created_at",System.currentTimeMillis());
        sql.insertWithOnConflict("ai_photo_analysis",null,row,android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);return result;
    }
    public static String readable(JSONObject result){
        StringBuilder text=new StringBuilder(result.optString("caption",""));
        for(String key:new String[]{"title_candidates","composition_notes"}){
            JSONArray values=result.optJSONArray(key);if(values==null)continue;
            text.append(key.equals("title_candidates")?"\n标题候选：":"\n构图建议：");
            for(int i=0;i<Math.min(3,values.length());i++){String value=values.optString(i);text.append("\n· ").append(value.substring(0,Math.min(300,value.length())));}
        }
        String style=result.optString("cover_style","");if(!style.isBlank())text.append("\n封面建议：").append(com.memoframe.app.magazine.CoverStyle.valueOf(style).title);
        return text.toString();
    }
}
