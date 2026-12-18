package com.memoframe.app;
import com.memoframe.app.social.SocialStore;
import org.junit.Test;
import static org.junit.Assert.*;
public class SocialRulesTest {
    @Test public void permitsTextOnlyAndPhotoOnlyPosts(){
        SocialStore.validatePost("今天的光线","","PUBLIC",0);
        SocialStore.validatePost("","青岛","FRIENDS",9);
        SocialStore.validatePost("给自己的记录","","PRIVATE",0);
    }
    @Test public void rejectsEmptyOversizedAndInvalidAudience(){
        rejected("  ","PUBLIC",0);rejected("a","UNKNOWN",1);rejected("a","PUBLIC",10);
        rejected("a".repeat(2001),"PUBLIC",1);
    }
    private void rejected(String body,String range,int count){
        try{SocialStore.validatePost(body,"",range,count);fail("Expected validation error");}catch(IllegalArgumentException expected){}
    }
}
