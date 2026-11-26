package com.app.glassesApp.nav;

import static android.content.Context.MODE_PRIVATE;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.util.Log;

import java.util.List;
import java.util.Locale;

/**
 * 定位工具（
 * 使用系统 LocationManager 定位，并把结果写入 SharedPreferences("Location")
 */
public class LocationHelper {

    public interface LocationCallback {
        void onResult(boolean success, String city, double lat, double lon);
    }

    /**
     * 触发一次系统定位（异步）。定位完成后写入 SharedPreferences("Location")。
     * 注意：调用方需已授予 ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION。
     */
    public static void initLocation(final Context context, final LocationCallback callback) {
        try {
            final LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                if (callback != null) callback.onResult(false, "", 0, 0);
                return;
            }
            // 先取最后一次已知位置，避免等待
            Location last = null;
            try {
                last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            } catch (Exception ignore) {
            }
            if (last == null) {
                try {
                    last = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                } catch (Exception ignore) {
                }
            }
            if (last == null) {
                try {
                    last = lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
                } catch (Exception ignore) {
                }
            }
            if (last != null) {
                saveAndCallback(context, last, callback);
                return;
            }
            // 无缓存位置则单次请求
            try {
                lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, location -> {
                    if (location != null) {
                        saveAndCallback(context, location, callback);
                    } else {
                        if (callback != null) callback.onResult(false, "", 0, 0);
                    }
                }, null);
            } catch (Exception e) {
                Log.e("定位", "requestSingleUpdate 失败", e);
                if (callback != null) callback.onResult(false, "", 0, 0);
            }
        } catch (Exception e) {
            Log.e("定位", "initLocation 失败", e);
            if (callback != null) callback.onResult(false, "", 0, 0);
        }
    }

    private static void saveAndCallback(Context context, Location loc, LocationCallback callback) {
        double lat = loc.getLatitude();
        double lon = loc.getLongitude();
        String city = "";
        String adcode = "";
        try {
            Geocoder geocoder = new Geocoder(context, Locale.CHINA);
            List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);
            if (addresses != null && !addresses.isEmpty()) {
                Address a = addresses.get(0);
                if (a.getLocality() != null) {
                    city = a.getLocality();
                } else if (a.getSubAdminArea() != null) {
                    city = a.getSubAdminArea();
                } else if (a.getAdminArea() != null) {
                    city = a.getAdminArea();
                }
                if (city != null) {
                    city = city.replace("市", "");
                }
            }
        } catch (Exception e) {
            Log.e("定位", "反地理编码失败", e);
        }
        SharedPreferences.Editor editor = context.getSharedPreferences("Location", MODE_PRIVATE).edit();
        editor.putFloat("latitude", (float) lat);
        editor.putFloat("longitude", (float) lon);
        editor.putString("city", city);
        editor.putString("cityCode", "");
        editor.putString("adcode", adcode);
        editor.apply();
        Log.d("定位", "定位成功: lat=" + lat + " lon=" + lon + " city=" + city);
        if (callback != null) callback.onResult(true, city, lat, lon);
    }
}
