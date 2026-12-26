package com.memoframe.app;
import com.memoframe.app.revisit.ActivityHistory;
import java.time.LocalDate;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;
public class ActivityHistoryTest {
    @Test public void emptyAndInactiveDaysDoNotCreateStreaks(){
        assertEquals(0,ActivityHistory.longest(Map.of()));
        assertEquals(0,ActivityHistory.longest(Map.of(LocalDate.of(2026,1,1),new ActivityHistory.Day(0,0))));
    }
    @Test public void streakUsesConsecutiveDatesRegardlessOfMediaCounts(){
        var a=LocalDate.of(2026,1,1);
        assertEquals(3,ActivityHistory.longest(Map.of(a,new ActivityHistory.Day(1,0),a.plusDays(1),new ActivityHistory.Day(0,8),
                a.plusDays(2),new ActivityHistory.Day(2,3),a.plusDays(5),new ActivityHistory.Day(1,0))));
    }
    @Test public void zeroDaysBreakContinuity(){
        var a=LocalDate.of(2026,1,1);
        assertEquals(1,ActivityHistory.longest(Map.of(a,new ActivityHistory.Day(1,0),a.plusDays(1),new ActivityHistory.Day(0,0),a.plusDays(2),new ActivityHistory.Day(1,0))));
    }
}
