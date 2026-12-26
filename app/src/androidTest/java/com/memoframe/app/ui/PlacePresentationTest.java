package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.media.*;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlacePresentationTest {
    private Context isolated(){
        var original=InstrumentationRegistry.getInstrumentation().getTargetContext();String suffix=UUID.randomUUID().toString();
        return new android.content.ContextWrapper(original){
            @Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){return original.getSharedPreferences(name+suffix,mode);}
        };
    }
    @Test public void mapCoverChoicesSurviveReloadAndClusterMerges(){
        var context=isolated();var covers=new MapCovers(context);
        assertEquals(1,covers.cover(List.of(1L,2L)));covers.choose(2);
        assertEquals(2,new MapCovers(context).cover(List.of(1L,2L)));
        covers.choose(3);assertEquals(3,covers.cover(List.of(1L,2L,3L)));
        assertEquals(2,covers.cover(List.of(1L,2L)));assertEquals(9,covers.cover(List.of(9L)));
    }
    @Test public void legacyProvinceCacheIsNotCountedAsCityAndDuplicatePhotosCountOnce(){
        var context=isolated();var cache=context.getSharedPreferences("place_names",0);
        cache.edit().putString("22.54:114.06city","广东省").putString("22.54:114.06label","中国 · 广东省").commit();
        assertEquals("",new PlaceNames(context).cached(22.54,114.06).city());
        assertTrue(new PlaceNames(context).needsLookup(22.54,114.06));
        cache.edit().putInt("22.54:114.06city_version",2).putString("22.54:114.06city","深圳市")
                .putString("22.54:114.06country_code","CN").putString("22.54:114.06admin","广东省").commit();
        var photos=List.of(new PhotoPlaceStore.Located(null,22.54,114.06,""),new PhotoPlaceStore.Located(null,22.541,114.061,""),new PhotoPlaceStore.Located(null,40,116,""));
        var stats=FootprintSummary.compute(context,new PhotoPlaceStore.Album(photos,List.of()),0);
        assertEquals(1,stats.cities());assertEquals(2,stats.cityLocated());assertEquals(3,stats.located());
    }
    @Test public void detailImagesKeepPortraitAndPanoramaAspectRatios(){
        var inst=InstrumentationRegistry.getInstrumentation();var context=inst.getTargetContext();
        inst.runOnMainSync(()->{
            var image=PhotoViews.fullImage(context);
            for(int[] size:new int[][]{{150,300},{600,150}}){
                var bitmap=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                image.setImageBitmap(bitmap);
                image.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                assertEquals(300*size[1]/size[0],image.getMeasuredHeight());
                assertEquals(android.widget.ImageView.ScaleType.FIT_CENTER,image.getScaleType());
                image.setImageDrawable(null);bitmap.recycle();
            }
        });
    }
}
