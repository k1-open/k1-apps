package com.app.glassesApp;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.app.glassesApp.nav.AmapNavigator;
import com.app.glassesApp.nav.CoordUtil;
import com.app.glassesApp.nav.GaodeBroadcasting;
import com.app.glassesApp.nav.GaodeKeyWordSearch;
import com.app.glassesApp.nav.LocationHelper;
import com.app.glassesApp.nav.LocationResult;
import com.app.glassesApp.nav.LocationPrefs;
import com.app.glassesApp.nav.NavChildMode;
import com.app.glassesApp.nav.NavIntentParser;
import com.app.glassesApp.nav.NavType;
import com.app.glassesApp.nav.NeighborhoodSearch;
import com.app.glassesApp.nav.OnPoiSearchListener;
import com.app.glassesApp.nav.ReverseGeography;
import com.app.glassesApp.nav.RoutePlanApi;
import com.app.glassesApp.nav.SearchResultAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import utils.BleManager;
import utils.R1Protocol;

/**
 * 导航界面（整合 deepseekXunFei 导航逻辑）
 * 未连接眼镜也可正常导航：输入目的地 → 意图解析 → 高德 POI 搜索 → 结果列表 → 点击调起高德导航
 */
public class NavigationActivity extends AppCompatActivity {

    private static final int REQ_LOCATION = 200;

    private TextView tvLocState;
    private TextView tvNavStatus;
    private TextView tvResultTitle;
    private EditText etDestination;
    private RecyclerView rvResults;

    private NavIntentParser navIntentParser;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private List<LocationResult> results = new ArrayList<>();
    private android.content.BroadcastReceiver debugNavReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_navigation);
        utils.WindowInsetsUtil.applySystemBars(this, R.id.navRoot);

        tvLocState = findViewById(R.id.tvLocState);
        tvNavStatus = findViewById(R.id.tvNavStatus);
        tvResultTitle = findViewById(R.id.tvResultTitle);
        etDestination = findViewById(R.id.etDestination);
        rvResults = findViewById(R.id.rvResults);
        Button btnSearch = findViewById(R.id.btnSearch);
        Button btnGoHome = findViewById(R.id.btnGoHome);
        Button btnGoWork = findViewById(R.id.btnGoWork);
        Button btnWhereAmI = findViewById(R.id.btnWhereAmI);

        navIntentParser = new NavIntentParser(this);
        rvResults.setLayoutManager(new LinearLayoutManager(this));

        findViewById(R.id.btnNavBack).setOnClickListener(v -> finish());
        btnSearch.setOnClickListener(v -> onSearchClick());
        btnGoHome.setOnClickListener(v -> goHomeOrWork("home"));
        btnGoWork.setOnClickListener(v -> goHomeOrWork("work"));
        btnWhereAmI.setOnClickListener(v -> whereAmI());
        etDestination.setOnEditorActionListener((v, actionId, event) -> {
            onSearchClick();
            return true;
        });

        // 恢复已有定位显示
        if (LocationPrefs.getLatitude(this) != 0) {
            tvLocState.setText(R.string.nav_loc_ready);
        }

        // 让眼镜同步切到导航屏（协议 6.3：0x12，cmd=0xFF，屏幕 ID=6）
        BleManager.getInstance(this).switchScreen(R1Protocol.SCREEN_NAV);

        // 仅 debug 包：adb 注入一条"已选定路线"，验证 0x10 是否真的推到眼镜
        if (BuildConfig.DEBUG) {
            debugNavReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    String name = intent.getStringExtra("name");
                    String addr = intent.getStringExtra("addr");
                    double lat = intent.getDoubleExtra("lat", 0);
                    double lon = intent.getDoubleExtra("lon", 0);
                    if (TextUtils.isEmpty(name) || lat == 0 || lon == 0) {
                        toast("DEBUG_NAV 缺少 name/lat/lon");
                        return;
                    }
                    startNavTo(new LocationResult(addr == null ? "" : addr, name, lon, lat, null));
                }
            };
            androidx.core.content.ContextCompat.registerReceiver(this, debugNavReceiver,
                    new android.content.IntentFilter("com.app.glassesApp.DEBUG_NAV"),
                    androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
        }
    }

    // ===================== 动作分发 =====================

    private void onSearchClick() {
        String text = etDestination.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            toast("请输入目的地，例如：导航到深圳北站 / 附近的医院 / 回家");
            return;
        }
        // 非导航意图提示
        if (!NavIntentParser.isNavRelated(text)) {
            toast("未识别到导航意图，试试：导航到XX / 附近的XX / 回家");
            return;
        }
        tvNavStatus.setText("正在解析指令…");
        hideResults();
        executor.execute(() -> {
            NavChildMode mode = navIntentParser.parse(text);
            runOnUiThread(() -> dispatch(mode));
        });
    }

    private void dispatch(NavChildMode mode) {
        if (mode == null || mode.getType() == null) {
            tvNavStatus.setText(R.string.nav_unknown);
            return;
        }
        switch (mode.getType()) {
            case NavType.NEARBY:
                nearbySearch(mode.getLocation());
                break;
            case NavType.KEYWORD:
                keyWordSearch(mode.getLocation());
                break;
            case NavType.NAVIGATION_UNKNOWN_ADDRESS:
                tvNavStatus.setText(R.string.nav_unknown);
                break;
            case NavType.NAVIGATION_ADDRESS_INVALIDATOR:
                tvNavStatus.setText(R.string.nav_invalid);
                break;
            case NavType.CONTROL_NAV:
                if ("exit".equals(mode.getLocation())) {
                    GaodeBroadcasting.exitNavigation(this);
                    NavPushService.stop(this);
                    tvNavStatus.setText(R.string.nav_exit_ok);
                } else {
                    tvNavStatus.setText(R.string.nav_continue_ok);
                }
                break;
            case NavType.GOHOMETOWORK:
                GaodeBroadcasting.goHomeToWord("work".equals(mode.getLocation()) ? 1 : 0, this);
                tvNavStatus.setText("已向高德发送回家/回公司指令");
                break;
            case NavType.HOMECOMPANY:
                setHomeOrCompany("work".equals(mode.getLocation()) ? 1 : 0);
                break;
            case NavType.LOCATIONCONST:
                whereAmI();
                break;
            default:
                tvNavStatus.setText(R.string.nav_unknown);
                break;
        }
    }

    // ===================== 附近搜索 =====================

    private void nearbySearch(String keyword) {
        if (!checkLocationPermission()) {
            requestLocationPermission(() -> nearbySearch(keyword));
            return;
        }
        tvNavStatus.setText("正在定位并搜索附近…");
        LocationHelper.initLocation(this, (success, city, lat, lon) -> {
            if (!success || lat == 0) {
                runOnUiThread(() -> tvNavStatus.setText(R.string.nav_loc_fail));
                return;
            }
            String lonLat = lon + "," + lat;
            NeighborhoodSearch.search(keyword, lonLat, 5000, new OnPoiSearchListener() {
                @Override
                public void onSuccess(List<LocationResult> list) {
                    runOnUiThread(() -> showResults(list, "附近「" + keyword + "」"));
                }

                @Override
                public void onError(String error) {
                    runOnUiThread(() -> {
                        tvNavStatus.setText("搜索失败：" + error);
                    });
                }
            }, NavigationActivity.this);
        });
    }

    // ===================== 关键字搜索 =====================

    private void keyWordSearch(String keyword) {
        if (!checkLocationPermission()) {
            requestLocationPermission(() -> keyWordSearch(keyword));
            return;
        }
        tvNavStatus.setText("正在搜索目的地…");
        LocationHelper.initLocation(this, (success, city, lat, lon) -> {
            GaodeKeyWordSearch.searchInAmap(NavigationActivity.this, keyword, city, new OnPoiSearchListener() {
                @Override
                public void onSuccess(List<LocationResult> list) {
                    runOnUiThread(() -> showResults(list, "目的地「" + keyword + "」"));
                }

                @Override
                public void onError(String error) {
                    runOnUiThread(() -> tvNavStatus.setText("搜索失败：" + error));
                }
            });
        });
    }

    // ===================== 结果展示 =====================

    private void showResults(List<LocationResult> list, String title) {
        if (list == null || list.isEmpty()) {
            tvNavStatus.setText("未查询到相关内容");
            return;
        }
        results.clear();
        results.addAll(list);
        tvResultTitle.setText(title + "（" + list.size() + " 个结果，点击开始导航）");
        tvResultTitle.setVisibility(android.view.View.VISIBLE);
        rvResults.setVisibility(android.view.View.VISIBLE);
        tvNavStatus.setVisibility(android.view.View.GONE);
        rvResults.setAdapter(new SearchResultAdapter(results, this::startNavTo));
    }

    private void hideResults() {
        tvResultTitle.setVisibility(android.view.View.GONE);
        rvResults.setVisibility(android.view.View.GONE);
        tvNavStatus.setVisibility(android.view.View.VISIBLE);
    }

    /**
     * 选定一条结果（=选定路线）后：
     * 1) 用高德路线规划算出总距离/总时长/下一步动作，推 0x10 给眼镜导航屏；
     * 2) 再调起高德 App 导航。
     * 起点优先用已缓存的定位，没有就先定位一次。
     */
    private void startNavTo(LocationResult result) {
        tvNavStatus.setVisibility(android.view.View.VISIBLE);
        tvNavStatus.setText("正在规划路线…");

        double lon = LocationPrefs.getLongitude(this);
        double lat = LocationPrefs.getLatitude(this);
        if (lat != 0 && lon != 0) {
            planAndPush(result, lon, lat);
            return;
        }
        if (!checkLocationPermission()) {
            requestLocationPermission(() -> startNavTo(result));
            return;
        }
        LocationHelper.initLocation(this, (success, city, lat2, lon2) -> {
            if (success && lat2 != 0) {
                planAndPush(result, lon2, lat2);
            } else {
                // 定位失败：至少把目的地名推给眼镜，不让导航屏空着
                pushNav(result, R1Protocol.NAV_STRAIGHT, 0, 0, 0, 0, result.getName());
                launchNavigation(result);
            }
        });
    }

    private void planAndPush(LocationResult result, double originLonWgs, double originLatWgs) {
        // 系统定位是 WGS-84，高德 Web 服务要 GCJ-02
        double[] gcj = CoordUtil.wgs84ToGcj02(originLonWgs, originLatWgs);
        RoutePlanApi.driving(gcj[0], gcj[1],
                result.getLongitude(), result.getLatitude(), new RoutePlanApi.Callback() {
                    @Override
                    public void onSuccess(RoutePlanApi.Plan plan) {
                        int nextM = plan.steps.isEmpty() ? 0 : plan.steps.get(0).distanceM;
                        int action = plan.steps.isEmpty() ? R1Protocol.NAV_STRAIGHT : plan.steps.get(0).navAction;
                        String road = plan.steps.isEmpty() ? "" : plan.steps.get(0).road;
                        if (TextUtils.isEmpty(road)) road = result.getName();

                        boolean pushed = pushNav(result, action, 0, plan.distanceM,
                                plan.durationS, nextM, road);
                        ensureNotifPermission();
                        // 首帧之后交给后台服务：边定位边刷 0x10（首帧都没发出去就不用起服务了）
                        if (pushed) {
                            NavPushService.start(NavigationActivity.this, plan, result.getName());
                        }

                        final boolean ok = pushed;
                        final boolean linked = utils.BleManager.getInstance(NavigationActivity.this).isConnected();
                        runOnUiThread(() -> tvNavStatus.setText("导航中 → " + result.getName()
                                + " · " + fmtDistance(plan.distanceM)
                                + " · " + fmtDuration(plan.durationS)
                                + (ok ? " · 已同步眼镜（行驶中自动刷新）"
                                      : linked ? " · 蓝牙包长不足，眼镜端未同步"
                                               : " · 眼镜未连接，仅手机导航")));
                        launchNavigation(result);
                    }

                    @Override
                    public void onError(String msg) {
                        // 规划失败也把目的地推过去，行为与"开始导航"一致
                        boolean pushed = pushNav(result, R1Protocol.NAV_STRAIGHT, 0, 0, 0, 0, result.getName());
                        runOnUiThread(() -> {
                            if (pushed) tvNavStatus.setText("导航中 → " + result.getName() + " · 已同步目的地");
                        });
                        launchNavigation(result);
                    }
                });
    }

    /** 发 0x10 导航帧到眼镜，返回是否已写入 GATT */
    private boolean pushNav(LocationResult result, int navAction, int speedKmh,
                            long remainDistanceM, int remainTimeS, int nextDistM, String roadName) {
        boolean ok = BleManager.getInstance(this).sendNavData(navAction, speedKmh,
                remainDistanceM, remainTimeS, nextDistM, roadName);
        android.util.Log.d("NavPush", "0x10 action=" + navAction + " dist=" + remainDistanceM
                + " time=" + remainTimeS + " next=" + nextDistM + " road=" + roadName + " -> " + ok);
        return ok;
    }

    private void launchNavigation(LocationResult result) {
        // 延迟 1.2 秒再调起高德，让用户先看到"已同步眼镜"的状态
        runOnUiThread(() -> tvNavStatus.postDelayed(() -> {
            try {
                AmapNavigator.startNavigationByUri(this,
                        result.getName(), result.getLatitude(), result.getLongitude(), result.getAddress());
                toast("已调起高德导航到：" + result.getName());
            } catch (Exception e) {
                toast("调起高德失败：" + e.getMessage());
            }
        }, 1200));
    }

    private static String fmtDistance(long m) {
        if (m <= 0) return "距离未知";
        if (m < 1000) return m + "米";
        return String.format(java.util.Locale.getDefault(), "%.1f公里", m / 1000.0);
    }

    private static String fmtDuration(int s) {
        if (s <= 0) return "时间未知";
        int min = Math.max(1, s / 60);
        if (min < 60) return min + "分钟";
        return (min / 60) + "小时" + (min % 60) + "分";
    }

    // ===================== 回家 / 回公司 / 位置 =====================

    private void goHomeOrWork(String type) {
        if (!checkLocationPermission()) {
            requestLocationPermission(() -> goHomeOrWork(type));
            return;
        }
        // 高德广播方式回家/回公司
        GaodeBroadcasting.goHomeToWord("work".equals(type) ? 1 : 0, this);
        tvNavStatus.setText("已向高德地图发送「回家/回公司」指令");
    }

    private void setHomeOrCompany(int code) {
        if (!checkLocationPermission()) {
            requestLocationPermission(() -> setHomeOrCompany(code));
            return;
        }
        tvNavStatus.setText("正在定位并设置家/公司…");
        LocationHelper.initLocation(this, (success, city, lat, lon) -> {
            if (!success || lat == 0) {
                runOnUiThread(() -> tvNavStatus.setText(R.string.nav_loc_fail));
                return;
            }
            GaodeBroadcasting.BroadcastingActivate(code, NavigationActivity.this);
            runOnUiThread(() -> tvNavStatus.setText("已向高德发送「设置" + (code == 0 ? "家" : "公司") + "」指令"));
        });
    }

    private void whereAmI() {
        if (!checkLocationPermission()) {
            requestLocationPermission(this::whereAmI);
            return;
        }
        tvNavStatus.setText("正在定位…");
        LocationHelper.initLocation(this, (success, city, lat, lon) -> {
            if (!success || lat == 0) {
                runOnUiThread(() -> tvNavStatus.setText(R.string.nav_loc_fail));
                return;
            }
            String lonLat = lon + "," + lat;
            new ReverseGeography().reverseGeographyApi(lonLat, new ReverseGeography.successApi() {
                @Override
                public void success(String formattedAddress) {
                    runOnUiThread(() -> {
                        if (formattedAddress != null && !formattedAddress.trim().isEmpty()) {
                            tvNavStatus.setText("您当前所在位置：" + formattedAddress);
                        } else {
                            tvNavStatus.setText("您当前坐标：" + lonLat);
                        }
                    });
                }
            });
        });
    }

    // ===================== 定位权限 =====================

    /** Android 13+ 前台服务通知需要运行时权限，缺了只是看不到通知，不影响同步 */
    private void ensureNotifPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (ContextCompat.checkSelfPermission(this, "android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED) return;
        ActivityCompat.requestPermissions(this,
                new String[]{"android.permission.POST_NOTIFICATIONS"}, 2002);
    }

    private boolean checkLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationPermission(Runnable afterGrant) {
        if (ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_FINE_LOCATION)) {
            toast("导航搜索需要定位权限，用于获取当前位置与城市");
        }
        String[] perms;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms = new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        } else {
            perms = new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        }
        pendingAction = afterGrant;
        ActivityCompat.requestPermissions(this, perms, REQ_LOCATION);
    }

    private Runnable pendingAction;

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                tvLocState.setText(R.string.nav_loc_ready);
                if (pendingAction != null) {
                    Runnable r = pendingAction;
                    pendingAction = null;
                    r.run();
                }
            } else {
                tvNavStatus.setText(R.string.nav_loc_fail);
                toast("未授予定位权限，附近搜索将无法使用");
            }
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        if (debugNavReceiver != null) {
            unregisterReceiver(debugNavReceiver);
            debugNavReceiver = null;
        }
        super.onDestroy();
        executor.shutdownNow();
    }
}
