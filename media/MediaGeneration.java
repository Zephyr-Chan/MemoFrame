package com.memoframe.app.media;

import android.content.Context;
import android.provider.MediaStore;

/** Provider version guards generation resets; unavailable OEM support falls back to periodic scans. */
public final class MediaGeneration {
    public static String signature(Context context){
        try{
            StringBuilder value=new StringBuilder();
            for(String volume:new java.util.TreeSet<>(MediaStore.getExternalVolumeNames(context))){
                String version=MediaStore.getVersion(context,volume);if(version==null)return "";
                value.append(volume).append(':').append(version).append(':').append(MediaStore.getGeneration(context,volume)).append(';');
            }return value.toString();
        }catch(RuntimeException unavailable){return "";}
    }
}
