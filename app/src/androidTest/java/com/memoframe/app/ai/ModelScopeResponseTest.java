package com.memoframe.app.ai;

import org.junit.Test;
import static org.junit.Assert.*;

public class ModelScopeResponseTest {
    @Test public void acceptsProviderFormattingAndNormalizesFields() throws Exception {
        String response="```json\n{\"caption\":\"海岸风景\",\"title_candidates\":[\"海风\",\"山海\",\"蓝色\",\"多余\"],\"composition_notes\":\"前景增加了纵深感\",\"cover_style\":\"EDITORIAL\"}\n```";
        var result=ModelScopeClient.normalize(response);
        assertEquals("海岸风景",result.getString("caption"));
        assertEquals(3,result.getJSONArray("title_candidates").length());
        assertEquals(1,result.getJSONArray("composition_notes").length());
        assertTrue(ModelScopeClient.readable(result).contains("前景增加了纵深感"));
        assertTrue(ModelScopeClient.readable(result).contains("纸本刊头"));
        assertEquals("",ModelScopeClient.normalize("{\"caption\":\"海边\",\"cover_style\":\"未知风格\"}").optString("cover_style"));
    }
}
