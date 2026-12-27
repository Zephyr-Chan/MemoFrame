package com.memoframe.app.revisit;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** 按操作日期汇总整理记录，供日历和热力图查询。
 * A contribution is one distinct media item viewed on one local calendar day. */
public final class ActivityHistory {
    public record Day(int photos,int videos) {/** 将照片和视频两项数量相加，作为这一天的总数。 */ public int total(){return photos+videos;}}
    public record Year(int year,Map<LocalDate,Day> days,int total,int active,int longest,int month,long allTime) {}
    /** 用本地日历日期作为当天的统计键，记录本次整理的数量和来源，供个人中心查询。 */
    public static void record(SQLiteDatabase sql,String kind,long id) {
        ContentValues row=new ContentValues();row.put("local_day",LocalDate.now().toString());row.put("media_kind",kind);
        row.put("asset_id",id);row.put("first_at",System.currentTimeMillis());
        sql.insertWithOnConflict("review_activity",null,row,SQLiteDatabase.CONFLICT_IGNORE);
    }
    /** 把数据库里实际有记录的日期放入按日查询的映射，同时推算全年数量、活跃日期和可见月份。 */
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
    /** 在按日排列的记录里累计连续天数，出现间隔后重新计数。 */
    public static int longest(Map<LocalDate,Day> days) {
        int best=0,run=0;LocalDate previous=null;
        for(var date:new java.util.TreeSet<>(days.keySet())) {
            if(days.get(date).total()<=0)continue;
            run=previous!=null&&previous.plusDays(1).equals(date)?run+1:1;best=Math.max(best,run);previous=date;
        }return best;
    }
}
