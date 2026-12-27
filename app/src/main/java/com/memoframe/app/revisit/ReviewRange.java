package com.memoframe.app.revisit;

import java.time.LocalDate;
import java.time.ZoneId;

/** 计算回顾筛选的时间边界，统一处理起止日期。
 * An inclusive local date window, independent of batch size and media category. */
public record ReviewRange(LocalDate start,LocalDate end) {
    /** 创建 ReviewRange，保存start、end供后续方法使用。 */
    public ReviewRange {
        if((start==null)!=(end==null)||start!=null&&end.isBefore(start))throw new IllegalArgumentException("结束日期不能早于开始日期");
    }
    /** 两个日期都不指定时，表示查询所有拍摄时间，组大小仍由回顾页决定。 */
    public static ReviewRange all(){return new ReviewRange(null,null);}
    /** 从保存的起止日期还原时间范围，无法还原时由默认范围接手。 */
    public static ReviewRange parse(String start,String end){
        if(start==null||start.isBlank()||end==null||end.isBlank())return all();
        return new ReviewRange(LocalDate.parse(start),LocalDate.parse(end));
    }
    /** 生成页面需要显示的标签。 */
    public String label(){return start==null?"全部时间":start.equals(end)?start.toString():start+" — "+end;}
    /** 以起始日期的本地日界线作为查询下界。 */
    public long fromMillis(){return start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();}
    /** 将结束日换算为查询上界，确保结束日晚上拍摄的照片也能被选中。 */
    public long untilMillis(){return end.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();}
}
