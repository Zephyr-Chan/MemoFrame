package com.memoframe.app.media;

import java.text.Normalizer;
import java.util.Locale;

/** A province is not a city. County-level fallback is kept only when it names a city. */
public final class CityIdentity {
    private CityIdentity() {}
    private static String clean(String value) { return value == null ? "" : value.trim(); }
    public static String city(String locality, String subAdmin, String admin) {
        String local=clean(locality), sub=clean(subAdmin), state=clean(admin);
        if (!local.isEmpty()) return local;
        if (sub.endsWith("市")) return sub;
        for (String municipality : new String[]{"北京","上海","天津","重庆","香港","澳门"})
            if (state.startsWith(municipality)) return municipality;
        return "";
    }
    public static String key(String country, String admin, String city) {
        String name=normalize(city);
        if(name.endsWith("市")) name=name.substring(0,name.length()-1);
        return name.isEmpty()?"":normalize(country)+":"+normalize(admin).replaceAll("(?:特别行政区|省|市)$","")+":"+name;
    }
    private static String normalize(String value) {
        return Normalizer.normalize(clean(value),Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
    }
}
