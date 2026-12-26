package com.memoframe.app.media;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static com.memoframe.app.media.MediaIndex.Refresh.*;
import static com.memoframe.app.media.PhotoAccess.Scope.*;

public class MediaIndexTest {
    @Test public void unchangedFullAccessOnlyRevalidatesPickerAfterInterval() {
        assertEquals(SKIP, MediaIndex.decide(FULL, false, true, "v1", "v1"));
        assertEquals(CHECK_PICKER, MediaIndex.decide(FULL, false, false, "v1", "v1"));
        assertEquals(SCAN, MediaIndex.decide(NONE, false, false, "v1", "v1"));
    }

    @Test public void permissionChangesAndForcedRefreshNeverReuseRecentIndex() {
        assertEquals(SCAN, MediaIndex.decide(SELECTED, false, true, "v1", "v1"));
        assertEquals(SCAN, MediaIndex.decide(FULL, true, true, "v1", "v1"));
        assertEquals(SCAN, MediaIndex.decide(FULL, false, true, "v2", "v1"));
    }

    @Test public void missingGenerationFallsBackToTimer() {
        assertEquals(SKIP, MediaIndex.decide(FULL, false, true, "", "v1"));
        assertEquals(SCAN, MediaIndex.decide(FULL, false, false, "", "v1"));
    }
}
