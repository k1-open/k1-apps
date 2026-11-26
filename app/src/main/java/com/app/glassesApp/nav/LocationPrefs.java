package com.app.glassesApp.nav;

import static android.content.Context.MODE_PRIVATE;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 统一访问 SharedPreferences("Location")
 */
public class LocationPrefs {

    public static void save(Context context, float lat, float lon, String city, String cityCode, String adcode) {
        SharedPreferences.Editor editor = context.getSharedPreferences("Location", MODE_PRIVATE).edit();
        editor.putFloat("latitude", lat);
        editor.putFloat("longitude", lon);
        editor.putString("city", city == null ? "" : city);
        editor.putString("cityCode", cityCode == null ? "" : cityCode);
        editor.putString("adcode", adcode == null ? "" : adcode);
        editor.apply();
    }

    public static String getCity(Context context) {
        return context.getSharedPreferences("Location", MODE_PRIVATE).getString("city", "");
    }

    public static String getCityCode(Context context) {
        return context.getSharedPreferences("Location", MODE_PRIVATE).getString("cityCode", "");
    }

    public static String getAdcode(Context context) {
        return context.getSharedPreferences("Location", MODE_PRIVATE).getString("adcode", "");
    }

    public static float getLatitude(Context context) {
        return context.getSharedPreferences("Location", MODE_PRIVATE).getFloat("latitude", 0);
    }

    public static float getLongitude(Context context) {
        return context.getSharedPreferences("Location", MODE_PRIVATE).getFloat("longitude", 0);
    }

    public static String getLonLat(Context context) {
        float lat = getLatitude(context);
        float lon = getLongitude(context);
        if (lat == 0 && lon == 0) return "";
        return lon + "," + lat;
    }

    // 供无 Context 场景使用（NeighborhoodSearch 静态方法内调用）
    private static String cachedLonLat = "";

    public static void setCachedLonLat(String lonLat) {
        cachedLonLat = lonLat;
    }

    public static String getCachedLonLat() {
        return cachedLonLat;
    }
}
