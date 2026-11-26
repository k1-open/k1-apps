package com.app.glassesApp.nav;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

/**
 * 高德导航调起
 * 优先使用手机版高德地图 URI（androidamap://），兼容车机版 androidauto://
 */
public class AmapNavigator {

    /**
     * 通过 URI 调起高德导航到指定 POI
     *
     * @param context 上下文
     * @param poiName 目的地名称
     * @param lat     纬度
     * @param lon     经度
     * @param address 地址描述
     */
    public static String startNavigationByUri(Context context, String poiName, double lat, double lon, String address) {
        // 1. 手机版高德地图 URI（最常用）
        boolean phoneOk = tryStartByScheme(context,
                "androidamap://navi?sourceApplication=glassesApp&lat=" + lat + "&lon=" + lon
                        + "&poiname=" + Uri.encode(poiName) + "&dev=0&style=2");
        if (phoneOk) {
            return lon + "," + lat;
        }

        // 2. 车机版高德 URI
        boolean autoOk = tryStartByScheme(context,
                "androidauto://navi?lat=" + lat + "&lon=" + lon + "&name=" + Uri.encode(poiName));
        if (autoOk) {
            return lon + "," + lat;
        }

        // 3. 都没有安装：跳转高德网页版规划
        try {
            Uri webUri = Uri.parse("https://uri.amap.com/navigation?to=" + lon + "," + lat
                    + "," + Uri.encode(poiName) + "&mode=car&coordinate=gaode&callnative=0");
            context.startActivity(new Intent(Intent.ACTION_VIEW, webUri));
        } catch (Exception e) {
            Log.e("Navigation", "启动高德导航失败", e);
        }
        return lon + "," + lat;
    }

    private static boolean tryStartByScheme(Context context, String uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.e("Navigation", "URI 启动失败: " + uri, e);
            return false;
        }
    }
}
