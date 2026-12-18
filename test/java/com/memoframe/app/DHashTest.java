package com.memoframe.app;

import com.memoframe.app.media.DHash;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DHashTest {
    @Test public void constantExposureAndDirectionalGradients() {
        int[] leftToRight = new int[72];
        int[] rightToLeft = new int[72];
        for (int i = 0; i < leftToRight.length; i++) {
            leftToRight[i] = i % 9;
            rightToLeft[i] = 8 - i % 9;
        }
        assertEquals(0, DHash.distance(DHash.fingerprint(new int[72]), DHash.fingerprint(leftToRight)));
        assertEquals(64, DHash.distance(DHash.fingerprint(leftToRight), DHash.fingerprint(rightToLeft)));
    }
}
