package com.app.glassesApp.nav;

import static androidx.core.content.ContextCompat.startActivity;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 高德地图广播调用
 * 用于：设置家/公司、打开高德、回家/回公司
 */
public class GaodeBroadcasting {

    /**
     * @param context 上下文对象
     * @param code 0=家 1=公司
     */
    public static void BroadcastingActivate(int code, Context context) {
        Intent intent = new Intent();
        intent.setAction("AUTONAVI_STANDARD_BROADCAST_RECV");
        intent.putExtra("KEY_TYPE", 10070);
        intent.putExtra("EXTRA_TYPE", code);
        context.sendBroadcast(intent);
    }

    public static void top(Context context) {
        Intent intent = new Intent();
        Log.d("打开", "top: 打开高德");
        intent.setComponent(new ComponentName("com.autonavi.amapauto", "com.autonavi.amapauto.MainMapActivity"));
        try {
            startActivity(context, intent, null);
        } catch (ActivityNotFoundException e) {
            Log.d("Navigation", "成功启动高德地图");
        }
    }

    /**
     * 回家 / 回公司
     * @param code 0=回家 1=回公司
     */
    public static void goHomeToWord(int code, Context context) {
        Intent intent = new Intent();
        intent.setAction("AUTONAVI_STANDARD_BROADCAST_RECV");
        intent.putExtra("KEY_TYPE", 10040);
        intent.putExtra("DEST", code);//0 回家；1 回公司(int
        intent.putExtra("IS_START_NAVI", 0);//是否直接开始导航 0 是；1 否
        intent.putExtra("SOURCE_APP", "glassesApp");
        context.sendBroadcast(intent);
    }

    /**
     * 退出导航
     */
    public static void exitNavigation(Context context) {
        Intent intent = new Intent();
        intent.setAction("AUTONAVI_STANDARD_BROADCAST_RECV");
        intent.putExtra("KEY_TYPE", 10010);
        context.sendBroadcast(intent);
    }
}
