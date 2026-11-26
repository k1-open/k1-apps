package com.app.glassesApp.nav;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 高德周边 POI 搜索
 * 使用高德 Web 服务 API：v5/place/around
 */
public class NeighborhoodSearch {

    private static final String AMAP_KEY = com.app.glassesApp.BuildConfig.AMAP_KEY;
    private static OkHttpClient okHttpClient = new OkHttpClient();

    /**
     * 高德地图通过地址获取经纬度
     */
    public static void getLocation(String address, String city, LocationListener listener) {
        if (TextUtils.isEmpty(address) && TextUtils.isEmpty(city)) {
            if (listener != null) {
                listener.onSuccess("");
            }
            return;
        }
        String geturl;
        if (city.isEmpty()) {
            geturl = "http://restapi.amap.com/v3/geocode/geo?key=" + AMAP_KEY + "&address=" + address;
        } else {
            geturl = "http://restapi.amap.com/v3/geocode/geo?key=" + AMAP_KEY + "&address=" + address + "&city=" + city;
        }

        Request request = new Request.Builder().url(geturl).build();
        okHttpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                listener.onSuccess("");
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String jsonData = response.body().string();
                try {
                    JSONObject json = new JSONObject(jsonData);
                    JSONArray geocodes = json.getJSONArray("geocodes");
                    JSONObject geocode = geocodes.getJSONObject(0);
                    if (listener != null) {
                        listener.onSuccess(geocode.get("location").toString());
                    }
                } catch (Exception e) {
                    if (listener != null) {
                        listener.onSuccess("");
                    }
                }
            }
        });
    }

    public interface LocationListener {
        void onSuccess(String location);
    }

    /**
     * 周边搜索
     *
     * @param keywords 查询关键字
     * @param location 中心点坐标 "经度,纬度"（可为空，为空时使用已保存定位）
     * @param radius   查询半径（米）
     * @param context  上下文（读取已保存定位）
     */
    public static void search(String keywords, String location, int radius, OnPoiSearchListener onPoiSearchListener, Context context) {
        if (TextUtils.isEmpty(location)) {
            location = LocationPrefs.getLonLat(context);
        }
        Log.d("API坐标", "location: " + location);
        Log.d("API坐标", "keywords: " + keywords);
        Log.d("API坐标", "radius: " + radius);
        // 构造高德POI搜索URL
        String url = "https://restapi.amap.com/v5/place/around?location=" + location + "&keywords=" + keywords
                + "&radius=" + radius + "&key=" + AMAP_KEY + "&sortrule=distance&show_fields=photos";
        Request request = new Request.Builder().url(url).build();
        okHttpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                onPoiSearchListener.onError(e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String jsonData = response.body().string();
                try {
                    JSONObject json = new JSONObject(jsonData);
                    JSONArray pois = json.getJSONArray("pois");
                    Log.d("TAG", "onResponsepois: " + pois);
                    List<LocationResult> results = new ArrayList<>();
                    for (int i = 0; i < pois.length(); i++) {
                        JSONObject poi = pois.getJSONObject(i);
                        String name = poi.getString("name");
                        String address = poi.getString("address");
                        String loc = poi.getString("location"); // 格式 "经度,纬度"

                        String[] latLng = loc.split(",");
                        double longitude = Double.parseDouble(latLng[0]);
                        double latitude = Double.parseDouble(latLng[1]);
                        // 解析第一个.jpg图片
                        String firstJpgUrl = null;
                        if (poi.has("photos")) {
                            JSONArray photos = poi.getJSONArray("photos");
                            for (int j = 0; j < photos.length(); j++) {
                                String photoUrl = photos.getJSONObject(j).optString("url", "");
                                if (!photoUrl.isEmpty() && photoUrl.toLowerCase().endsWith(".jpg")) {
                                    firstJpgUrl = photoUrl;
                                    break;
                                }
                            }
                        }
                        results.add(new LocationResult(address, name, longitude, latitude, firstJpgUrl));
                    }
                    Log.d("TAG", "onResponse: " + results);
                    onPoiSearchListener.onSuccess(results);
                } catch (Exception e) {
                    onPoiSearchListener.onError("解析失败");
                }
            }
        });
    }
}
