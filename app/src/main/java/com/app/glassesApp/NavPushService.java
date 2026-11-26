package com.app.glassesApp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.app.glassesApp.nav.CoordUtil;
import com.app.glassesApp.nav.NavProgress;
import com.app.glassesApp.nav.RoutePlanApi;

import utils.BleManager;
import utils.R1Protocol;

/**
 * 后台导航同步服务：边行驶边刷眼镜 0x10 导航帧。
 *
 * 数据来源：系统定位（WGS-84）→ 转 GCJ-02 → 贴到规划路线上 → 算剩余距离/时间/下一转弯，
 * 节流后通过 BLE 推 0x10。
 */
public class NavPushService extends Service implements LocationListener {

    private static final String TAG = "NavPushSvc";
    private static final String CHANNEL_ID = "nav_push";
    private static final int NOTIF_ID = 4101;

    public static final String ACTION_START = "com.app.glassesApp.NAV_PUSH_START";
    public static final String ACTION_STOP = "com.app.glassesApp.NAV_PUSH_STOP";
    public static final String EXTRA_PLAN = "plan";
    public static final String EXTRA_DEST = "dest";

    private LocationManager lm;
    private RoutePlanApi.Plan plan;
    private String destName = "";

    private long lastPushAt;
    private long lastRemainM = -1;
    private int lastAction = -1;
    private int lastNextDist = -1;
    private int lastSpeed = -1;
    private boolean arrivedPushed;
    /** 连续推送失败次数（MTU 不足时避免空转） */
    private int pushFailCount;
    private boolean listening;
    private BroadcastReceiver debugPosReceiver;

    public static void start(Context ctx, RoutePlanApi.Plan plan, String destName) {
        if (plan == null) return;
        Intent i = new Intent(ctx, NavPushService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_PLAN, plan.toJson());
        i.putExtra(EXTRA_DEST, destName);
        ContextCompat.startForegroundService(ctx, i);
    }

    public static void stop(Context ctx) {
        Intent i = new Intent(ctx, NavPushService.class);
        i.setAction(ACTION_STOP);
        try {
            ctx.startService(i);
        } catch (Exception e) {
            Log.w(TAG, "stop 失败: " + e.getMessage());
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            destName = intent.getStringExtra(EXTRA_DEST) == null ? "" : intent.getStringExtra(EXTRA_DEST);
            try {
                plan = RoutePlanApi.Plan.fromJson(intent.getStringExtra(EXTRA_PLAN));
            } catch (Exception e) {
                Log.e(TAG, "解析路线失败", e);
                plan = null;
            }
        }
        if (plan == null || plan.steps.isEmpty()) {
            Log.w(TAG, "没有路线数据，停止服务");
            stopSelf();
            return START_NOT_STICKY;
        }

        // 换了一条新路线：重置节流状态
        lastPushAt = 0;
        lastRemainM = -1;
        lastAction = -1;
        lastNextDist = -1;
        lastSpeed = -1;
        arrivedPushed = false;

        Notification n = buildNotification("正在同步导航到眼镜…");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(NOTIF_ID, n);
        }

        startLocationUpdates();
        registerDebugReceiver();
        // 先用"路线起点"的角度推一帧，避免等待首个定位
        return START_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "导航同步",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, NavigationActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, NavPushService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("导航同步 · " + (destName.isEmpty() ? "眼镜" : destName))
                .setContentText(text)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi)
                .addAction(0, "结束同步", stopPi)
                .build();
    }

    private void startLocationUpdates() {
        if (listening) {
            Log.d(TAG, "定位监听已在运行，跳过重复注册");
            return;
        }
        try {
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000, 0, this, Looper.getMainLooper());
            }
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
            if (last != null) onLocationChanged(last);
            listening = true;
            Log.d(TAG, "定位监听已启动");
        } catch (SecurityException e) {
            Log.e(TAG, "缺定位权限", e);
        } catch (Exception e) {
            Log.e(TAG, "启动定位失败", e);
        }
    }

    @Override
    public void onLocationChanged(Location location) {
        if (location == null || plan == null) return;
        double[] gcj = CoordUtil.wgs84ToGcj02(location.getLongitude(), location.getLatitude());
        int speed = 0;
        if (location.hasSpeed()) speed = (int) Math.round(location.getSpeed() * 3.6);
        handleFix(gcj[0], gcj[1], speed);
    }

    /** 统一处理一个定位点（GCJ-02），节流后推送 */
    private void handleFix(double lon, double lat, int speedKmh) {
        NavProgress.Result p = NavProgress.compute(plan, lon, lat);
        Log.d(TAG, String.format("fix %.6f,%.6f -> 剩余%dm %ds 下一转弯%d m action=%d road=%s",
                lon, lat, p.remainM, p.remainS, p.nextDistM, p.action, p.road));

        long now = SystemClock.elapsedRealtime();
        boolean must = lastPushAt == 0
                || p.action != lastAction
                || Math.abs(p.remainM - lastRemainM) >= 50
                || Math.abs(p.nextDistM - lastNextDist) >= 40
                || Math.abs(speedKmh - lastSpeed) >= 10
                || (now - lastPushAt) >= 20000;

        if (!must) return;

        boolean ok = BleManager.getInstance(this).sendNavData(
                p.action, Math.max(0, Math.min(255, speedKmh)),
                p.remainM, Math.max(0, Math.min(65535, p.remainS)),
                Math.max(0, Math.min(65535, p.nextDistM)), p.road);
        Log.d(TAG, "推送 0x10 action=" + p.action + " remain=" + p.remainM + "s=" + p.remainS
                + " next=" + p.nextDistM + " road=" + p.road + " -> " + ok);

        // 连续发不出去（典型原因：本机蓝牙 MTU 太小，74 字节帧写不了）就别再空转
        if (ok) {
            pushFailCount = 0;
        } else if (++pushFailCount >= 3) {
            Log.d(TAG, "连续 " + pushFailCount + " 次推送失败，停止同步");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIF_ID,
                    buildNotification("同步失败：本机蓝牙不支持大包传输"));
            stopLocationUpdates();
            stopForeground(false);
            stopSelf();
            return;
        }

        lastPushAt = now;
        lastRemainM = p.remainM;
        lastAction = p.action;
        lastNextDist = p.nextDistM;
        lastSpeed = speedKmh;

        updateNotification(p);

        if (p.arrived && !arrivedPushed) {
            arrivedPushed = true;
            Log.d(TAG, "已到达，停止同步");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification("已到达 " + destName + "，导航同步结束"));
            stopLocationUpdates();
            stopForeground(false);
            stopSelf();
        }
    }

    private void updateNotification(NavProgress.Result p) {
        String text = "剩余 " + fmtDistance(p.remainM) + " · " + fmtDuration(p.remainS)
                + " · 下个转弯 " + p.nextDistM + "米";
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(text));
    }

    private static String fmtDistance(long m) {
        if (m < 1000) return m + "米";
        return String.format(java.util.Locale.getDefault(), "%.1f公里", m / 1000.0);
    }

    private static String fmtDuration(int s) {
        int min = Math.max(1, s / 60);
        if (min < 60) return min + "分钟";
        return (min / 60) + "小时" + (min % 60) + "分";
    }

    private void stopLocationUpdates() {
        try {
            if (lm != null) lm.removeUpdates(this);
        } catch (Exception ignore) {
        }
        listening = false;
    }

    private void registerDebugReceiver() {
        if (!BuildConfig.DEBUG) return;
        debugPosReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                double lon = intent.getDoubleExtra("lon", 0);
                double lat = intent.getDoubleExtra("lat", 0);
                int speed = intent.getIntExtra("speed", 0);
                if (lon == 0 || lat == 0) return;
                // 调试注入按 GCJ-02 处理，直接走同一套计算
                handleFix(lon, lat, speed);
            }
        };
        ContextCompat.registerReceiver(this, debugPosReceiver,
                new IntentFilter("com.app.glassesApp.DEBUG_NAV_POS"),
                ContextCompat.RECEIVER_EXPORTED);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopLocationUpdates();
        if (debugPosReceiver != null) {
            try {
                unregisterReceiver(debugPosReceiver);
            } catch (Exception ignore) {
            }
            debugPosReceiver = null;
        }
        // 停服务时把眼镜导航屏置空闲，避免残留旧数据
        BleManager.getInstance(this).sendNavData(R1Protocol.NAV_IDLE, 0, 0, 0, 0, "");
        Log.d(TAG, "服务结束");
    }

    // 旧版 LocationListener 兼容
    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onProviderDisabled(String provider) {
    }
}
