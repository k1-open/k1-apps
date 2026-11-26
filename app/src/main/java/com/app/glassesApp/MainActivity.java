package com.app.glassesApp;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.HashMap;
import java.util.Map;

import utils.BleManager;
import utils.ControlManager;
import utils.RoomCURD_new;

public class MainActivity extends AppCompatActivity {


    private long id;//唯一自增id

    private String username;//用户名

    private String email;//用户邮箱

    private String phone;//用户电话号码

    private String password;//用户密码

    public LinearLayout linearLayout;//变量名表示
    public RoomCURD_new curdNew;

    public ControlManager controlManager;

    private Button addDeviceButton;
    private TextView addDeviceHint;
    private boolean connecting = false;
    private BleManager.Listener bleListener;

    private static final int REQ_BLE_PERM = 3001;
    private static final int REQ_AUDIO_PERM = 3002;

    private TextView voiceHint;
    private TextView voiceToggle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        utils.WindowInsetsUtil.applySystemBars(this, R.id.main);
        curdNew = new RoomCURD_new();
        curdNew.CURD_init();
        initRoom();
        init_control();
        initBle();
        initPhoneVoice();
    }
    public void init_control(){
        Map<Integer, View> viewMap = new HashMap<>();
        viewMap.put(1001, findViewById(R.id.profileEntry));//1001 完善信息/登录入口
        viewMap.put(1002, findViewById(R.id.Translate));//1002 翻译宫格
        viewMap.put(1003, findViewById(R.id.Navigate));//1003 导航宫格
        viewMap.put(1004, findViewById(R.id.Transcribe));//1004 转录宫格
        viewMap.put(1005, findViewById(R.id.Todo));//1005 待办宫格
        viewMap.put(1006, findViewById(R.id.AiAssistant));//1006 AI 助手宫格
        controlManager = new ControlManager(viewMap);
        controlManager.bindAllClickEvents(this);

    }

    // ===================== 手机语音控制 =====================
    private void initPhoneVoice() {
        voiceHint = findViewById(R.id.voiceHint);
        voiceToggle = findViewById(R.id.voiceToggle);

        boolean wantOn = getSharedPreferences("voice_cfg", MODE_PRIVATE)
                .getBoolean("phone_voice_on", false);
        if (wantOn && hasAudioPermission() && utils.PhoneVoiceCommand.isAvailable(this)) {
            utils.PhoneVoiceCommand.start(this);
        }
        refreshVoiceUi();

        voiceToggle.setOnClickListener(v -> {
            if (utils.PhoneVoiceCommand.isRunning()) {
                utils.PhoneVoiceCommand.stop();
                getSharedPreferences("voice_cfg", MODE_PRIVATE).edit()
                        .putBoolean("phone_voice_on", false).apply();
                Toast.makeText(this, "手机语音控制已关闭", Toast.LENGTH_SHORT).show();
            } else {
                if (!hasAudioPermission()) {
                    ActivityCompat.requestPermissions(this,
                            new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM);
                    return;
                }
                if (!utils.PhoneVoiceCommand.isAvailable(this)) {
                    Toast.makeText(this, "本机没有可用的语音识别服务", Toast.LENGTH_SHORT).show();
                    return;
                }
                utils.PhoneVoiceCommand.start(this);
                getSharedPreferences("voice_cfg", MODE_PRIVATE).edit()
                        .putBoolean("phone_voice_on", true).apply();
                Toast.makeText(this, "已开启，说「打开导航」试试", Toast.LENGTH_SHORT).show();
            }
            refreshVoiceUi();
        });
    }

    private void refreshVoiceUi() {
        if (voiceHint == null) return;
        if (!utils.PhoneVoiceCommand.isAvailable(this)) {
            voiceHint.setText("手机语音控制 · 本机无系统语音识别服务");
            voiceToggle.setText("不可用");
            voiceToggle.setEnabled(false);
            return;
        }
        voiceToggle.setEnabled(true);
        if (utils.PhoneVoiceCommand.isRunning()) {
            voiceHint.setText("手机语音控制 · 监听中，说「打开导航」");
            voiceToggle.setText("关闭");
        } else {
            voiceHint.setText("手机语音控制 · 未开启");
            voiceToggle.setText("开启");
        }
    }

    private boolean hasAudioPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ===================== BLE 连接入口 =====================
    private void initBle() {
        addDeviceButton = findViewById(R.id.addDeviceButton);
        addDeviceHint = findViewById(R.id.addDeviceHint);

        BleManager ble = BleManager.getInstance(this);
        bleListener = new BleManager.Listener() {
            @Override
            public void onScanFound(BluetoothDevice device, int rssi) {
                runOnUiThread(() -> {
                    if (!ble.isConnected() && !connecting) {
                        connecting = true;
                        addDeviceHint.setText(R.string.ble_found_connecting);
                        ble.connect(device);
                    }
                });
            }

            @Override
            public void onScanFinished() {
                runOnUiThread(() -> {
                    if (!ble.isConnected() && !connecting) {
                        addDeviceHint.setText(R.string.ble_not_found);
                    }
                });
            }

            @Override
            public void onConnected(String deviceName) {
                runOnUiThread(() -> {
                    connecting = false;
                    addDeviceHint.setText(R.string.ble_connected);
                    addDeviceButton.setText(R.string.ble_disconnect);
                });
            }

            @Override
            public void onDisconnected() {
                runOnUiThread(() -> {
                    connecting = false;
                    addDeviceHint.setText(R.string.ble_disconnected);
                    addDeviceButton.setText(R.string.add_device_action);
                });
            }

            @Override
            public void onDeviceInfo(String info) {
                runOnUiThread(() -> addDeviceHint.setText(getString(R.string.ble_connected) + "：" + info));
            }

            @Override
            public void onFrame(int frameType, byte[] payload) {
            }

            @Override
            public void onLog(String message) {
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show());
            }
        };
        ble.setListener(bleListener);

        refreshBleState();

        addDeviceButton.setOnClickListener(v -> {
            if (ble.isConnected()) {
                ble.disconnect();
                return;
            }
            if (!ble.isBluetoothEnabled()) {
                Toast.makeText(this, R.string.ble_off, Toast.LENGTH_SHORT).show();
                return;
            }
            if (!hasBlePermission()) {
                requestBlePermission();
                return;
            }
            startScan();
        });
    }

    private void startScan() {
        connecting = false;
        addDeviceHint.setText(R.string.ble_scanning);
        BleManager.getInstance(this).startScan();
    }

    private void refreshBleState() {
        BleManager ble = BleManager.getInstance(this);
        if (ble.isConnected()) {
            addDeviceHint.setText(R.string.ble_connected);
            addDeviceButton.setText(R.string.ble_disconnect);
        } else {
            addDeviceHint.setText(R.string.ble_disconnected);
            addDeviceButton.setText(R.string.add_device_action);
        }
    }

    private boolean hasBlePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBlePermission() {
        String[] perms;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms = new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        } else {
            perms = new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        }
        ActivityCompat.requestPermissions(this, perms, REQ_BLE_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BLE_PERM) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                startScan();
            } else {
                Toast.makeText(this, R.string.ble_no_permission, Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQ_AUDIO_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                utils.PhoneVoiceCommand.start(this);
                getSharedPreferences("voice_cfg", MODE_PRIVATE).edit()
                        .putBoolean("phone_voice_on", true).apply();
                Toast.makeText(this, "已开启，说「打开导航」试试", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "没有录音权限，语音控制开不了", Toast.LENGTH_SHORT).show();
            }
            refreshVoiceUi();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从其他页面返回时，恢复本页的 BLE 监听（其他页 onDestroy 会置空 listener）
        BleManager.getInstance(this).setListener(bleListener);
        refreshBleState();
        refreshVoiceUi();
    }

    //数据库操作
    private void initRoom() {
//        curdNew.roomInstall.Install(this);//新增
//        curdNew.roomGetAllUsers.getAllUsers(this);//查询全部
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        BleManager.getInstance(this).setListener(null);
    }
}
