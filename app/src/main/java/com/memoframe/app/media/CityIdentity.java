package com.memoframe.app.media;

import java.text.Normalizer;
import java.util.Locale;

/** 规范城市名称与分组标识，减少同一城市因写法不同被重复统计。
 * A province is not a city. County-level fallback is kept only when it names a city. */
public final class CityIdentity {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private CityIdentity() {}
    /** 整理首尾空格并处理空输入。 */
    private static String clean(String value) { return value == null ? "" : value.trim(); }
    /** 提取可用于城市展示的地域名称。 */
    public static String city(String locality, String subAdmin, String admin) {
        String local=clean(locality), sub=clean(subAdmin), state=clean(admin);
        if (!local.isEmpty()) return local;
        if (sub.endsWith("市")) return sub;
        for (String municipality : new String[]{"北京","上海","天津","重庆","香港","澳门"})
            if (state.startsWith(municipality)) return municipality;
        return "";
    }
    /** 用规范化后的城市和上级行政区组合分组键，避免把异地同名城市合并。 */
    public static String key(String country, String admin, String city) {
        String name=normalize(city);
        if(name.endsWith("市")) name=name.substring(0,name.length()-1);
        return name.isEmpty()?"":normalize(country)+":"+normalize(admin).replaceAll("(?:特别行政区|省|市)$","")+":"+name;
    }
    /** 统一输入格式。 */
    private static String normalize(String value) {
        return Normalizer.normalize(clean(value),Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
    }
}
