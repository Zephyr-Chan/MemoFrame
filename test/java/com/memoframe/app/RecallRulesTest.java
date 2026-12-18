package com.memoframe.app;

import com.memoframe.app.media.PlaceNames;
import com.memoframe.app.revisit.Recalls;
import java.time.LocalDate;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecallRulesTest {
    @Test public void anniversaryRequiresEarlierYearAndSameCalendarDay() {
        LocalDate today=LocalDate.of(2026,12,18);
        assertTrue(Recalls.anniversary(LocalDate.of(2025,12,18),today));
        assertFalse(Recalls.anniversary(today,today));
        assertFalse(Recalls.anniversary(today.plusYears(1),today));
        assertFalse(Recalls.anniversary(LocalDate.of(2025,12,17),today));
        assertFalse(Recalls.anniversary(LocalDate.of(2024,2,29),LocalDate.of(2025,2,28)));
        assertTrue(Recalls.anniversary(LocalDate.of(2020,2,29),LocalDate.of(2024,2,29)));
    }
    @Test public void placeCaptionsHideCoordinatesButKeepHumanNames() {
        assertEquals("",PlaceNames.readable("22.60300, 113.08300"));
        assertEquals("",PlaceNames.readable("-33.86°, 151.20°"));
        assertEquals("",PlaceNames.readable("邻近照片推算（已确认）"));
        assertEquals("",PlaceNames.readable(null));
        assertEquals("中国 · 青岛",PlaceNames.readable("中国 · 青岛"));
        assertEquals("Route 1.5",PlaceNames.readable("Route 1.5"));
    }
}
