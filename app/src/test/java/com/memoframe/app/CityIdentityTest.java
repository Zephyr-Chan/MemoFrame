package com.memoframe.app;

import com.memoframe.app.media.CityIdentity;
import org.junit.Test;
import static org.junit.Assert.*;

public class CityIdentityTest {
    @Test public void provincesAndCountiesDoNotInflateCityTotals(){
        assertEquals("",CityIdentity.city(null,null,"广东省"));
        assertEquals("",CityIdentity.city(null,"Orange County","California"));
        assertEquals("中山市",CityIdentity.city(null,"中山市","广东省"));
        assertEquals("上海",CityIdentity.city(null,null,"上海市"));
        assertEquals("London",CityIdentity.city(" London ",null,"England"));
    }
    @Test public void equivalentNamesCollapseButDifferentStatesRemainDistinct(){
        assertEquals(CityIdentity.key("CN","广东省","深圳市"),CityIdentity.key("cn","广东省"," 深圳 "));
        assertEquals(CityIdentity.key("US","CA","Los Angeles"),CityIdentity.key("us","ca","LOS   ANGELES"));
        assertNotEquals(CityIdentity.key("US","IL","Springfield"),CityIdentity.key("US","MA","Springfield"));
        assertEquals("",CityIdentity.key("CN","广东省",""));
        assertEquals(CityIdentity.key("CN","上海","上海"),CityIdentity.key("CN","上海市","上海市"));
    }
}
