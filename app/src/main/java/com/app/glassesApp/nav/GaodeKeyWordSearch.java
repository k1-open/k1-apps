package com.app.glassesApp.nav;

import android.content.Context;
import android.net.Uri;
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
 * 高德关键字 POI 搜索
 * 使用高德 Web 服务 API：v3/place/text
 */
public class GaodeKeyWordSearch {

    private static final String AMAP_KEY = com.app.glassesApp.BuildConfig.AMAP_KEY;

    public static void searchInAmap(Context context, String keyword, String city, OnPoiSearchListener listener) {
        if (AMAP_KEY == null || AMAP_KEY.trim().isEmpty()) {
            listener.onError("未配置高德 Web 服务 Key（见 secrets.properties.example）");
            return;
        }
        OkHttpClient client = new OkHttpClient();

        if (TextUtils.isEmpty(city)) {
            city = getSavedCity(context);
        }
        Log.d("TAG", "searchInAmap: " + city);
        // 构造高德POI搜索URLz
        String url = "https://restapi.amap.com/v3/place/text?key=" + AMAP_KEY + "&keywords="
                + Uri.encode(keyword) + "&city=" + city + "&offset=20&extensions=all&citylimit=true";
        Log.d("请求", "searchInAmap: " + url);
        Request request = new Request.Builder()
                .url(url)
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                listener.onError(e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                String jsonData = response.body().string();
                try {
                    JSONObject json = new JSONObject(jsonData);
                    Log.d("TAG", "关键字: " + json);
                    JSONArray pois = json.getJSONArray("pois");
                    Log.d("TAG", "关键字: " + pois);
                    List<LocationResult> results = new ArrayList<>();

                    for (int i = 0; i < pois.length(); i++) {
                        JSONObject poi = pois.getJSONObject(i);
                        String name = poi.getString("name");
                        String address = poi.getString("address");
                        String location = poi.getString("location"); // 格式 "经度,纬度"

                        String[] latLng = location.split(",");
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
                                    break; // 只取第一张
                                }
                            }
                        }
                        results.add(new LocationResult(address, name, longitude, latitude, firstJpgUrl));
                    }

                    listener.onSuccess(results);
                } catch (Exception e) {
                    listener.onError("解析失败");
                }
            }
        });
    }

    private static String getSavedCity(Context context) {
        return context.getSharedPreferences("Location", android.content.Context.MODE_PRIVATE)
                .getString("city", "");
    }
}
