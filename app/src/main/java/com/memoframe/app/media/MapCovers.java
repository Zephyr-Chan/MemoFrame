package com.memoframe.app.media;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;

/** 按位置和用户选择决定地图标记使用哪张照片。
 * Preferences refer to photo IDs; zooming can merge groups without losing cover choices. */
public final class MapCovers {
    private final SharedPreferences preferences;
    /** 初始化 MapCovers，将上下文保存在实例中。 */
    public MapCovers(Context context) { preferences=context.getSharedPreferences("map_covers",Context.MODE_PRIVATE); }
    /** 记录当前地图分组由用户指定的照片标识，让重绘和重开时都能重新找到这张封面。 */
    public void choose(long photo) {
        long next=preferences.getLong("sequence",0)+1;
        preferences.edit().putLong("photo_"+photo,next).putLong("sequence",next).apply();
    }
    /** 从可用照片中确定封面，供卡片或详情预览。 */
    public long cover(List<Long> photos) {
        if(photos.isEmpty())return -1;
        long result=photos.get(0), newest=0;
        for(long id:photos){long rank=preferences.getLong("photo_"+id,0);if(rank>newest){newest=rank;result=id;}}
        return result;
    }
}
