package com.memoframe.app.media;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.json.JSONException;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Coarse offline country lookup from the same Natural Earth map used for drawing. */
public final class OfflineCountries {
    private record Ring(String name,double[] points,double minX,double maxX,double minY,double maxY) {
        boolean contains(double lon,double lat){
            if(lon<minX||lon>maxX||lat<minY||lat>maxY)return false;
            boolean inside=false;
            for(int i=0,j=points.length-2;i<points.length;j=i,i+=2){
                double y1=points[i+1],y2=points[j+1];
                if((y1>lat)!=(y2>lat) && lon<(points[j]-points[i])*(lat-y1)/(y2-y1)+points[i])inside=!inside;
            }
            return inside;
        }
    }

    private static volatile List<Ring> rings = List.of();
    private static volatile List<double[]> outlines = List.of();

    /** Drawing and country lookup share the same ordered outer rings. Treat coordinates as read-only. */
    public static List<double[]> outlines() { return outlines; }

    public static synchronized void load(Context context) {
        if (!outlines.isEmpty()) return;
        try (var input = context.getAssets().open("world-countries.geojson")) {
            var buffer = new ByteArrayOutputStream();
            byte[] bytes = new byte[8192];
            int count;
            while ((count = input.read(bytes)) != -1) buffer.write(bytes, 0, count);
            String json = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            JSONArray features = new JSONObject(json).getJSONArray("features");
            List<Ring> regions = new ArrayList<>();
            List<double[]> paths = new ArrayList<>();
            for (int i = 0; i < features.length(); i++) {
                JSONObject feature = features.getJSONObject(i);
                JSONObject properties = feature.getJSONObject("properties");
                String name = properties.optString("NAME_ZH", properties.optString("NAME"));
                JSONObject geometry = feature.getJSONObject("geometry");
                JSONArray coords = geometry.getJSONArray("coordinates");
                boolean single = "Polygon".equals(geometry.getString("type"));
                for (int k = 0; k < (single ? 1 : coords.length()); k++) {
                    JSONArray polygon = single ? coords : coords.getJSONArray(k);
                    Ring ring = parseRing(name, polygon.getJSONArray(0));
                    regions.add(ring);
                    paths.add(ring.points());
                }
            }
            rings = List.copyOf(regions);
            outlines = List.copyOf(paths);
        } catch (IOException | JSONException ignored) {
            // The view can still show the coarse map, and cached place names remain available.
        }
    }

    private static Ring parseRing(String name, JSONArray ring) throws JSONException {
        double[] points = new double[ring.length() * 2];
        double minX = 180, maxX = -180, minY = 90, maxY = -90;
        for (int i = 0; i < ring.length(); i++) {
            JSONArray point = ring.getJSONArray(i);
            double x = point.getDouble(0), y = point.getDouble(1);
            points[i * 2] = x;
            points[i * 2 + 1] = y;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        return new Ring(name, points, minX, maxX, minY, maxY);
    }

    public static String at(double lat, double lon) {
        for (Ring ring : rings) if (ring.contains(lon, lat)) return ring.name();
        return "";
    }
}
