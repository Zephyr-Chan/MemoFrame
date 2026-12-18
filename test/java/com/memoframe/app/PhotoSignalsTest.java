package com.memoframe.app;
import com.memoframe.app.media.PhotoSignals;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhotoSignalsTest {
    @Test public void reportsPixelFactsWithoutClaimingAestheticQuality(){
        var dark=PhotoSignals.measure(new int[]{0xff000000,0xff000000},2,1);
        assertEquals(1,dark.dark(),0);assertEquals(0,dark.light(),0);assertEquals(2,dark.aspect(),0);
        assertTrue(PhotoSignals.coverAdvice(dark).contains("横幅"));
        var white=PhotoSignals.measure(new int[]{0xffffffff},1,1);assertEquals(1,white.light(),0);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsInvalidDimensions(){PhotoSignals.measure(new int[1],2,2);}
}
