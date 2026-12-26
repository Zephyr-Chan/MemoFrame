package com.memoframe.app.media;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;

/** Preferences refer to photo IDs; zooming can merge groups without losing cover choices. */
public final class MapCovers {
    private final SharedPreferences preferences;
    public MapCovers(Context context) { preferences=context.getSharedPreferences("map_covers",Context.MODE_PRIVATE); }
    public void choose(long photo) {
        long next=preferences.getLong("sequence",0)+1;
        preferences.edit().putLong("photo_"+photo,next).putLong("sequence",next).apply();
    }
    public long cover(List<Long> photos) {
        if(photos.isEmpty())return -1;
        long result=photos.get(0), newest=0;
        for(long id:photos){long rank=preferences.getLong("photo_"+id,0);if(rank>newest){newest=rank;result=id;}}
        return result;
    }
}
