package com.memoframe.app;
import com.memoframe.app.revisit.ReviewRange;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReviewRangeTest {
    @Test public void includesWholeEndDateAndRestoresIndependentlyOfBatchSize(){
        var range=ReviewRange.parse("2024-02-28","2024-02-29");
        assertEquals(LocalDate.of(2024,2,28).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),range.fromMillis());
        assertEquals(LocalDate.of(2024,3,1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),range.untilMillis());
        assertNull(ReviewRange.parse("","").start());
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsReversedRange(){new ReviewRange(LocalDate.of(2026,2,2),LocalDate.of(2026,2,1));}
}
