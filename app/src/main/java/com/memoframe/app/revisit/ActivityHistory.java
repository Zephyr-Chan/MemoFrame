package com.memoframe.app.revisit;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** A contribution is one distinct media item viewed on one local calendar day. */
public final class ActivityHistory {
    public record Day(int photos,int videos) {public int total(){return photos+videos;}}
    public record Year(int year,Map<LocalDate,Day> days,int total,int active,int longest,int month,long allTime) {}
    public static void record(SQLiteDatabase sql,String kind,long id) {
        ContentValues row=new ContentValues();row.put("local_day",LocalDate.now().toString());row.put("media_kind",kind);
        row.put("asset_id",id);row.put("first_at",System.currentTimeMillis());
        sql.insertWithOnConflict("review_activity",null,row,SQLiteDatabase.CONFLICT_IGNORE);
    }
    public static Year year(MemoryDb db,int year) {
        Map<LocalDate,Day> days=new LinkedHashMap<>();int total=0,month=0;
        try(var c=db.getReadableDatabase().rawQuery("SELECT local_day,sum(media_kind='PHOTO'),sum(media_kind='VIDEO')"
                +" FROM review_activity WHERE local_day>=? AND local_day<? GROUP BY local_day ORDER BY local_day",
                new String[]{LocalDate.of(year,1,1).toString(),LocalDate.of(year+1,1,1).toString()})) {
            while(c.moveToNext()) {var date=LocalDate.parse(c.getString(0));Day day=new Day(c.getInt(1),c.getInt(2));days.put(date,day);
                total+=day.total();if(date.getMonth()==LocalDate.now().getMonth())month+=day.total();}
        }
        long all=android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),"SELECT count(*) FROM review_activity",null);
        return new Year(year,Map.copyOf(days),total,days.size(),longest(days),month,all);
    }
    public static int longest(Map<LocalDate,Day> days) {
        int best=0,run=0;LocalDate previous=null;
        for(var date:new java.util.TreeSet<>(days.keySet())) {
            if(days.get(date).total()<=0)continue;
            run=previous!=null&&previous.plusDays(1).equals(date)?run+1:1;best=Math.max(best,run);previous=date;
        }return best;
    }
}
