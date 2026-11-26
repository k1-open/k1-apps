package com.app.glassesApp.nav;

import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 逆地理编码：经纬度 → 地址
 */
public class ReverseGeography {

    private static final String AMAP_KEY = com.app.glassesApp.BuildConfig.AMAP_KEY;
    private static OkHttpClient okHttpClient = new OkHttpClient();
    public String formattedAddress;

    public String reverseGeographyApi(String location, successApi successApi) {
        String api = "https://restapi.amap.com/v3/geocode/regeo?output=json&location=" +
                location + "&key=" + AMAP_KEY + "&radius=1000&extensions=all";

        Request request = new Request.Builder().url(api).build();

        okHttpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                Log.e("ReverseGeo", "请求失败: " + e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                try {
                    String responseBody = response.body().string();
                    Log.d("ReverseGeo", "响应数据: " + responseBody);

                    JSONObject jsonObject = new JSONObject(responseBody);

                    // 检查API返回状态
                    String status = jsonObject.optString("status", "0");
                    if (!"1".equals(status)) {
                        String info = jsonObject.optString("info", "未知错误");
                        Log.e("ReverseGeo", "API错误: " + info);
                        return;
                    }

                    // 检查regeocode是否存在
                    if (!jsonObject.has("regeocode")) {
                        Log.e("ReverseGeo", "缺少regeocode字段");
                        return;
                    }

                    JSONObject regeocode = jsonObject.getJSONObject("regeocode");

                    // 解析格式化地址
                    formattedAddress = regeocode.optString("formatted_address", "");
                    Log.d("ReverseGeo", "格式化地址: " + formattedAddress);
                    if (successApi != null) {
                        successApi.success(formattedAddress);
                    }
                } catch (Exception e) {
                    Log.e("ReverseGeo", "解析错误: " + e.getMessage());
                }
            }
        });
        return formattedAddress;
    }

    public interface successApi {
        void success(String formattedAddress);
    }
}
