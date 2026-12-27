package com.memoframe.app.media;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Address;
import android.location.Geocoder;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 把定位信息转换成可展示的地名，处理缺失地址字段。
 * Cached place names; coordinates stay available to maps without appearing in photo captions. */
public final class PlaceNames {
    public record Name(String country, String city, String label) {}
    private final Context context;
    private final SharedPreferences cache;
    private static final int CITY_VERSION=2;
    /** 初始化 PlaceNames，将上下文保存在实例中。 */
    public PlaceNames(Context context) {
        this.context = context.getApplicationContext();
        cache = context.getSharedPreferences("place_names", Context.MODE_PRIVATE);
    }
    /** 按固定格式组合经纬度形成位置缓存键，让相邻照片能共用同一份地点结果。 */
    private String key(double lat, double lon) { return String.format(Locale.ROOT,"%.2f:%.2f",lat,lon); }
    /** 按位置键读取缓存的地址。 */
    public Name cached(double lat, double lon) {
        String k = key(lat,lon);
        return new Name(cache.getString(k+"country",""),cache.getInt(k+"city_version",0)==CITY_VERSION?cache.getString(k+"city",""):"",cache.getString(k+"label",""));
    }
    /** 把地点信息整理成城市分组键。 */
    public String cityKey(double lat,double lon) {
        String k=key(lat,lon);var name=cached(lat,lon);
        return CityIdentity.key(cache.getString(k+"country_code",name.country()),cache.getString(k+"admin",""),name.city());
    }
    /** 判断已有地点信息是否还需补全。 */
    public boolean needsLookup(double lat,double lon) {
        String k=key(lat,lon);
        return (cache.getInt(k+"city_version",0)!=CITY_VERSION || cache.getString(k+"city","").isBlank())
                && System.currentTimeMillis()-cache.getLong(k+"attempt",0)>86_400_000;
    }
    /** 读取回复里的结果或错误说明，转换成设置页能给用户看的提示。 */
    public static String readable(String label) {
        if (label == null || label.isBlank() || label.contains("GPS") || label.contains("推算")
                || label.contains("北纬") || label.contains("南纬")
                || label.matches("\\s*[+-]?[0-9]+(?:\\.[0-9]+)?\\s*°?\\s*[,，·]\\s*[+-]?[0-9]+(?:\\.[0-9]+)?\\s*°?\\s*")) return "";
        return label;
    }
    /** 先检查可复用的地名结果，需要时再调用系统反向地理编码并处理等待超时。
     *  Call on a worker thread. Failed lookups are retried after a day. */
    public String resolve(double lat, double lon, String existing) {
        String known = readable(existing);
        Name stored = cached(lat,lon);
        String k = key(lat,lon);
        if (!needsLookup(lat,lon) || !Geocoder.isPresent()) return known.isBlank()?stored.label():known;
        Address address = null;
        try {
            Geocoder geocoder = new Geocoder(context,Locale.getDefault());
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                Address[] found = new Address[1]; CountDownLatch ready = new CountDownLatch(1);
                geocoder.getFromLocation(lat,lon,1,new Geocoder.GeocodeListener() {
                    /** 接收系统反查到的地址列表，从可用字段提取地名。 */
                    @Override public void onGeocode(List<Address> values) { if(!values.isEmpty()) found[0]=values.get(0); ready.countDown(); }
                    /** 反查失败时也解除等待，让上层能返回缺少地名的结果。 */
                    @Override public void onError(String message) { ready.countDown(); }
                });
                if(ready.await(2,TimeUnit.SECONDS)) address=found[0];
            } else {
                List<Address> values=geocoder.getFromLocation(lat,lon,1);
                if(values!=null && !values.isEmpty()) address=values.get(0);
            }
        } catch (Exception unavailable) { if(unavailable instanceof InterruptedException) Thread.currentThread().interrupt(); }
        var editor=cache.edit().putLong(k+"attempt",System.currentTimeMillis());
        if(address==null) { editor.apply(); return known.isBlank()?stored.label():known; }
        String country=address.getCountryName()==null?"":address.getCountryName();
        String city=CityIdentity.city(address.getLocality(),address.getSubAdminArea(),address.getAdminArea());
        String area=city.isBlank()?(address.getAdminArea()==null?"":address.getAdminArea()):city;
        String label=country.equals(area)?area:country+(area.isBlank()?"":" · "+area);
        if(label.startsWith(" · ")) label=area;
        editor.putString(k+"country",country).putString(k+"country_code",address.getCountryCode()==null?country:address.getCountryCode())
                .putString(k+"admin",address.getAdminArea()==null?"":address.getAdminArea())
                .putString(k+"city",city).putString(k+"label",label).putInt(k+"city_version",CITY_VERSION).apply();
        return known.isBlank()?label:known;
    }
}
