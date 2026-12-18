package com.memoframe.app.media;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Address;
import android.location.Geocoder;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Cached place names; coordinates stay available to maps without appearing in photo captions. */
public final class PlaceNames {
    public record Name(String country, String city, String label) {}
    private final Context context;
    private final SharedPreferences cache;
    public PlaceNames(Context context) {
        this.context = context.getApplicationContext();
        cache = context.getSharedPreferences("place_names", Context.MODE_PRIVATE);
    }
    private String key(double lat, double lon) { return String.format(Locale.ROOT,"%.2f:%.2f",lat,lon); }
    public Name cached(double lat, double lon) {
        String k = key(lat,lon);
        return new Name(cache.getString(k+"country",""),cache.getString(k+"city",""),cache.getString(k+"label",""));
    }
    public static String readable(String label) {
        if (label == null || label.isBlank() || label.contains("GPS") || label.contains("推算")
                || label.contains("北纬") || label.contains("南纬")
                || label.matches("\\s*[+-]?[0-9]+(?:\\.[0-9]+)?\\s*°?\\s*[,，·]\\s*[+-]?[0-9]+(?:\\.[0-9]+)?\\s*°?\\s*")) return "";
        return label;
    }
    /** Call on a worker thread. Failed lookups are retried after a day. */
    public String resolve(double lat, double lon, String existing) {
        String known = readable(existing);
        if (!known.isBlank()) return known;
        Name stored = cached(lat,lon);
        if (!stored.label().isBlank()) return stored.label();
        String k = key(lat,lon);
        if (!Geocoder.isPresent() || System.currentTimeMillis()-cache.getLong(k+"at",0)<86_400_000) return "";
        Address address = null;
        try {
            Geocoder geocoder = new Geocoder(context,Locale.getDefault());
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                Address[] found = new Address[1]; CountDownLatch ready = new CountDownLatch(1);
                geocoder.getFromLocation(lat,lon,1,new Geocoder.GeocodeListener() {
                    @Override public void onGeocode(List<Address> values) { if(!values.isEmpty()) found[0]=values.get(0); ready.countDown(); }
                    @Override public void onError(String message) { ready.countDown(); }
                });
                if(ready.await(2,TimeUnit.SECONDS)) address=found[0];
            } else {
                List<Address> values=geocoder.getFromLocation(lat,lon,1);
                if(values!=null && !values.isEmpty()) address=values.get(0);
            }
        } catch (Exception unavailable) { if(unavailable instanceof InterruptedException) Thread.currentThread().interrupt(); }
        var editor=cache.edit().putLong(k+"at",System.currentTimeMillis());
        if(address==null) { editor.apply(); return ""; }
        String country=address.getCountryName()==null?"":address.getCountryName();
        String city=address.getLocality();
        if(city==null) city=address.getSubAdminArea();
        if(city==null) city=address.getAdminArea();
        if(city==null) city="";
        String label=country.equals(city)?city:country+(city.isBlank()?"":" · "+city);
        if(label.startsWith(" · ")) label=city;
        editor.putString(k+"country",country).putString(k+"city",city).putString(k+"label",label).apply();
        return label;
    }
}
