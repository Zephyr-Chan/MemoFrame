package com.memoframe.app.revisit;

import java.time.LocalDate;
import java.time.ZoneId;

/** An inclusive local date window, independent of batch size and media category. */
public record ReviewRange(LocalDate start,LocalDate end) {
    public ReviewRange {
        if((start==null)!=(end==null)||start!=null&&end.isBefore(start))throw new IllegalArgumentException("结束日期不能早于开始日期");
    }
    public static ReviewRange all(){return new ReviewRange(null,null);}
    public static ReviewRange parse(String start,String end){
        if(start==null||start.isBlank()||end==null||end.isBlank())return all();
        return new ReviewRange(LocalDate.parse(start),LocalDate.parse(end));
    }
    public String label(){return start==null?"全部时间":start.equals(end)?start.toString():start+" — "+end;}
    public long fromMillis(){return start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();}
    public long untilMillis(){return end.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();}
}
