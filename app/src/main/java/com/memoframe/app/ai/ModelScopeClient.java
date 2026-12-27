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

/** 组装用户发起的读图请求，把模型回复解析成界面可用的结果。
 * Native Java OpenAI-compatible transport, fixed to the official HTTPS host. No automatic uploads. */
public final class ModelScopeClient {
    public static final String BASE="https://api-inference.modelscope.cn/v1";
    private static final int PROMPT_VERSION=3;
    private final Context context;
    private final ModelScopeSettings settings;
    /** 从传入的页面取得应用上下文，供 ModelScopeClient 后续访问系统资源。 */
    public ModelScopeClient(Context context){this.context=context.getApplicationContext();settings=new ModelScopeSettings(context);}
    /**
     * 根据模型配置发出网络请求，处理 HTTP 状态并读回响应正文。
     * 通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     */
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
            if(status==401||status==403){
                String detail="";
                try (var error = connection.getErrorStream()) {
                    if (error != null) {
                        byte[] prefix = new byte[4096];
                        int length = 0, count;
                        while (length < prefix.length && (count = error.read(prefix, length, prefix.length - length)) > 0) {
                            length += count;
                        }
                        detail = new String(prefix, 0, length, StandardCharsets.UTF_8);
                    }
                }
                if(detail.contains("invalid_model")||detail.contains("no provider"))throw new IllegalArgumentException("该模型没有可用提供方或当前账户无权限，请选择推荐视觉模型");
                if(detail.contains("invalid_api_key"))throw new IllegalArgumentException("当前推理提供方的密钥无效，请切换模型或检查提供方配置");
                throw new IllegalArgumentException("模型访问未授权，请检查当前模型和魔搭凭据");
            }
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
    /** 从服务端的模型清单逐项取出可使用的模型名，供在线读图配置页选用。 */
    public List<String> models(CancellationSignal cancel)throws Exception{
        JSONArray data=request("/models",null,cancel).getJSONArray("data");List<String> ids=new ArrayList<>();
        for(int i=0;i<data.length();i++)ids.add(data.getJSONObject(i).getString("id"));return ids;
    }
    /** 把用户选中的图片和这次想问的内容组合为多模态请求，解析回复中的画面描述。 */
    private JSONObject vision(byte[] jpeg,CancellationSignal cancel,String localClues)throws Exception{
        if(settings.model().isBlank())throw new IllegalArgumentException("请先选择视觉模型");
        String prompt="你是摄影编辑。仅根据可见画面输出一个 JSON 对象，字段严格为 caption（中文字符串，最多100字）、title_candidates（字符串数组，最多3个短标题）、composition_notes（字符串数组，最多2条有依据的构图观察与建议）、cover_style（仅返回 EDITORIAL、OVERLAY、PLATE 三个英文值之一）。EDITORIAL=纸本刊头，OVERLAY=影像满版，PLATE=画廊留白。不要编造地点或经历，不把居中、暗调一律视为缺点。不确定可不建议。不要 Markdown。若提供本地模型线索，请与图片核对，不确定时忽略线索。";
        if(!localClues.isBlank())prompt+="\n本地分析线索："+localClues;
        JSONArray parts=new JSONArray().put(new JSONObject().put("type","text").put("text",prompt))
                .put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url","data:image/jpeg;base64,"+Base64.encodeToString(jpeg,Base64.NO_WRAP))));
        JSONObject body=new JSONObject().put("model",settings.model()).put("max_tokens",600).put("temperature",.2).put("enable_thinking",false)
                .put("messages",new JSONArray().put(new JSONObject().put("role","user").put("content",parts)));
        String value=request("/chat/completions",body,cancel).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
        return normalize(value);
    }

    /** 定位模型回复中最外层的一对花括号，把有效对象交给后续字段校验。 */
    static JSONObject normalize(String value)throws org.json.JSONException{
        int start=value.indexOf('{'),end=value.lastIndexOf('}');
        if(start<0||end<start)throw new IllegalArgumentException("模型没有返回可解析的图文结果，请重试或更换模型");
        JSONObject result=new JSONObject(value.substring(start,end+1));
        if(result.optString("caption","").isBlank())throw new IllegalArgumentException("模型未返回图像描述，请更换模型后重试");
        String style=result.optString("cover_style","");
        if(!List.of("EDITORIAL","OVERLAY","PLATE").contains(style))result.put("cover_style","");
        if(result.optString("caption","").length()>1000)throw new IllegalArgumentException("模型描述超出长度限制");
        normalizeList(result,"title_candidates",3);
        normalizeList(result,"composition_notes",2);
        return result;
    }
    /** 将回复中的建议条目统一整理成可展示的列表。 */
    private static void normalizeList(JSONObject result,String key,int cap)throws org.json.JSONException{
        JSONArray source=result.optJSONArray(key), clean=new JSONArray();
        if(source!=null){
            for(int i=0;i<source.length()&&clean.length()<cap;i++){
                Object value=source.opt(i);
                if(value instanceof String text&&!text.isBlank())clean.put(text.substring(0,Math.min(300,text.length())));
            }
        }else if(result.opt(key) instanceof String text&&!text.isBlank())clean.put(text.substring(0,Math.min(300,text.length())));
        result.put(key,clean);
    }
    /** 用内置样片走通读图流程，测试当前服务和模型是否可用。 */
    public JSONObject testDemo(CancellationSignal cancel)throws Exception{
        try(var input=context.getAssets().open("demo/coast.jpg")){
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int length;
            while((length=input.read(chunk))!=-1)buffer.write(chunk,0,length);return vision(buffer.toByteArray(),cancel,"");
        }
    }
    public record Analysis(JSONObject result,boolean cached) {}
    /**
     * 把用户请求分析的画面与提示组合，解析云端选片和构图建议。
     * 涉及的数据表为 media_asset、ai_photo_analysis，以占位参数限制查询范围。
     */
    public Analysis analyzeResult(Photo photo,CancellationSignal cancel,String localClues)throws Exception{
        cancel.throwIfCanceled();
        Stores stores=Stores.get(context);var sql=stores.db.getWritableDatabase();String model=settings.model();
        // Re-check exclusion eligibility immediately before reading image bytes, including old selections.
        var allowed=stores.media.read("SELECT a.* FROM media_asset a WHERE a.id=? AND "+com.memoframe.app.media.MediaLibrary.VISIBLE,""+photo.id());
        if(allowed.isEmpty())throw new IllegalArgumentException("该照片已被排除或访问权限已改变");
        try(var c=sql.rawQuery("SELECT result_json FROM ai_photo_analysis WHERE asset_id=? AND source_modified=? AND source_size=? AND model_id=? AND prompt_version=?",
                new String[]{""+photo.id(),""+photo.modified(),""+photo.size(),model,""+PROMPT_VERSION})){
            if(c.moveToFirst())return new Analysis(new JSONObject(c.getString(0)),true);
        }
        var image=PhotoBitmaps.decode(context.getContentResolver(),photo.uri(context.getFilesDir()),1024);byte[] jpeg;
        try{ByteArrayOutputStream output=new ByteArrayOutputStream();image.compress(android.graphics.Bitmap.CompressFormat.JPEG,80,output);jpeg=output.toByteArray();}
        finally{image.recycle();}
        JSONObject result=vision(jpeg,cancel,localClues);cancel.throwIfCanceled();ContentValues row=new ContentValues();
        row.put("asset_id",photo.id());row.put("source_modified",photo.modified());row.put("source_size",photo.size());row.put("model_id",model);
        row.put("prompt_version",PROMPT_VERSION);row.put("result_json",result.toString());row.put("created_at",System.currentTimeMillis());
        sql.insertWithOnConflict("ai_photo_analysis",null,row,android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);return new Analysis(result,false);
    }
    /** 读取回复里的结果或错误说明，转换成设置页能给用户看的提示。 */
    public static String readable(JSONObject result){
        StringBuilder text=new StringBuilder(result.optString("caption",""));
        for(String key:new String[]{"title_candidates","composition_notes"}){
            JSONArray values=result.optJSONArray(key);if(values==null)continue;
            text.append(key.equals("title_candidates")?"\n标题候选：":"\n构图建议：");
            for(int i=0;i<Math.min(3,values.length());i++){String value=values.optString(i);text.append("\n· ").append(value.substring(0,Math.min(300,value.length())));}
        }
        String style=result.optString("cover_style","");if(List.of("EDITORIAL","OVERLAY","PLATE").contains(style))text.append("\n封面建议：").append(com.memoframe.app.magazine.CoverStyle.valueOf(style).title);
        return text.toString();
    }
}
