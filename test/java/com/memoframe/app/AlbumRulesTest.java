package com.memoframe.app;
import com.memoframe.app.media.AlbumRules;
import org.junit.Test;
import static org.junit.Assert.*;
public class AlbumRulesTest {
    @Test public void sameNamedFoldersOnDifferentVolumesStaySeparate(){
        assertNotEquals(AlbumRules.key("external_primary","DCIM/Camera/","1"),AlbumRules.key("sdcard","DCIM/Camera/","1"));
    }
    @Test public void relativePathPreventsDisplayNameCollisions(){
        assertNotEquals(AlbumRules.key("external_primary","Pictures/QQ/Images/","2"),AlbumRules.key("external_primary","Pictures/WeChat/Images/","3"));
    }
    @Test public void missingPathsUseBucketFallback(){
        assertEquals("external_primary:bucket:27",AlbumRules.key("external_primary",null,"27"));
    }
}
