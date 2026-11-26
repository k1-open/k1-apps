package com.app.glassesApp.nav;

import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import utils.R1Protocol;

/**
 * 高德路线规划（驾车）。既给"开始导航"推首帧，也给后台持续刷新提供完整路段数据。
 * 注意：进来的坐标必须是 GCJ-02（系统 GPS 需先经 {@link CoordUtil#wgs84ToGcj02}）。
 */
public class RoutePlanApi {

    private static final String TAG = "RoutePlan";
    private static final String AMAP_KEY = com.app.glassesApp.BuildConfig.AMAP_KEY;

    /** 一个行驶路段（转弯前的这一段） */
    public static class Step {
        public int distanceM;
        public String road = "";
        public String instruction = "";
        public int navAction = R1Protocol.NAV_STRAIGHT;
        /** "lon,lat;lon,lat;..." GCJ-02 */
        public String polyline = "";
    }

    public static class Plan {
        public long distanceM;
        public int durationS;
        public List<Step> steps = new ArrayList<>();

        /** 序列化成 Intent extra 用的小 JSON */
        public String toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("d", distanceM);
                o.put("t", durationS);
                JSONArray arr = new JSONArray();
                for (Step s : steps) {
                    JSONObject so = new JSONObject();
                    so.put("d", s.distanceM);
                    so.put("r", s.road);
                    so.put("a", s.navAction);
                    so.put("i", s.instruction);
                    so.put("p", s.polyline);
                    arr.put(so);
                }
                o.put("s", arr);
                return o.toString();
            } catch (Exception e) {
                return "";
            }
        }

        public static Plan fromJson(String json) throws Exception {
            Plan p = new Plan();
            if (json == null || json.isEmpty()) return p;
            JSONObject o = new JSONObject(json);
            p.distanceM = o.optLong("d", 0);
            p.durationS = o.optInt("t", 0);
            JSONArray arr = o.optJSONArray("s");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject so = arr.getJSONObject(i);
                    Step s = new Step();
                    s.distanceM = so.optInt("d", 0);
                    s.road = so.optString("r", "");
                    s.navAction = so.optInt("a", R1Protocol.NAV_STRAIGHT);
                    s.instruction = so.optString("i", "");
                    s.polyline = so.optString("p", "");
                    p.steps.add(s);
                }
            }
            return p;
        }
    }

    public interface Callback {
        void onSuccess(Plan plan);

        void onError(String msg);
    }

    /**
     * @param originLon 起点经度 GCJ-02
     * @param originLat 起点纬度 GCJ-02
     */
    public static void driving(double originLon, double originLat,
                              double destLon, double destLat, final Callback cb) {
        if (AMAP_KEY == null || AMAP_KEY.trim().isEmpty()) {
            cb.onError("未配置高德 Web 服务 Key（复制 secrets.properties.example 为 secrets.properties 后填入）");
            return;
        }
        String url = "https://restapi.amap.com/v3/direction/driving?key=" + AMAP_KEY
                + "&origin=" + originLon + "," + originLat
                + "&destination=" + destLon + "," + destLat
                + "&extensions=base&strategy=0";
        Log.d(TAG, "route: " + url);

        OkHttpClient client = new OkHttpClient();
        client.newCall(new Request.Builder().url(url).build()).enqueue(new okhttp3.Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                Log.e(TAG, "规划请求失败", e);
                cb.onError(e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    cb.onSuccess(parse(body));
                } catch (Exception e) {
                    Log.e(TAG, "规划解析失败", e);
                    cb.onError(e.getMessage() == null ? "解析失败" : e.getMessage());
                }
            }
        });
    }

    static Plan parse(String body) throws Exception {
        JSONObject json = new JSONObject(body);
        if (!"1".equals(json.optString("status"))) {
            throw new Exception(json.optString("info", "规划失败"));
        }
        JSONObject route = json.optJSONObject("route");
        if (route == null) throw new Exception("没有路线");
        JSONArray paths = route.optJSONArray("paths");
        if (paths == null || paths.length() == 0) throw new Exception("没有路线");

        JSONObject path = paths.getJSONObject(0);
        Plan p = new Plan();
        p.distanceM = parseLong(path.optString("distance", "0"));
        p.durationS = (int) parseLong(path.optString("duration", "0"));

        JSONArray steps = path.optJSONArray("steps");
        if (steps != null) {
            for (int i = 0; i < steps.length(); i++) {
                JSONObject jo = steps.getJSONObject(i);
                Step s = new Step();
                s.distanceM = (int) parseLong(jo.optString("distance", "0"));
                s.instruction = jo.optString("instruction", "");
                String road = jo.optString("road", "");
                if (road.startsWith("[")) {
                    try {
                        JSONArray ra = new JSONArray(road);
                        road = ra.length() > 0 ? ra.optString(0, "") : "";
                    } catch (Exception ignored) {
                        road = "";
                    }
                }
                s.road = road;
                s.polyline = jo.optString("polyline", "");
                s.navAction = mapAction(jo.optString("action", "") + "|"
                        + jo.optString("assist_action", "") + "|" + s.instruction);
                p.steps.add(s);
            }
        }
        return p;
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** 高德 action / instruction → 协议 nav_action */
    static int mapAction(String s) {
        if (s == null) s = "";
        if (s.contains("环岛")) return R1Protocol.NAV_ROUNDABOUT;
        if (s.contains("掉头")) return R1Protocol.NAV_LEFT_UTURN;
        if (s.contains("左前") || s.contains("左前方")) return R1Protocol.NAV_SLIGHT_LEFT;
        if (s.contains("右前") || s.contains("右前方")) return R1Protocol.NAV_SLIGHT_RIGHT;
        if (s.contains("左")) return R1Protocol.NAV_LEFT;
        if (s.contains("右")) return R1Protocol.NAV_RIGHT;
        if (s.contains("到达")) return R1Protocol.NAV_ARRIVE;
        return R1Protocol.NAV_STRAIGHT;
    }
}
