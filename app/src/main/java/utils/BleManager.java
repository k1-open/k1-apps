package utils;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * R1 智能眼镜 BLE 连接管理（单例）
 *
 * - 扫描：按广播名 K1 或 Service UUID 4D530001-... 过滤
 * - 连接后订阅 CMD_NOTIFY(4D530002) CCCD，读 DEVICE_INFO(4D530004)
 * - 通过 DATA_WRITE(4D530003) 发送协议帧（导航/翻译/控制/心跳/时间同步）
 * - 每 3s 发心跳 Ping；连接后立即+每 60s 时间同步
 * - 断连自动重连
 */
public class BleManager {

    private static final String TAG = "BleManager";

    // UUID 定义（第 2 节）
    public static final String SERVICE_UUID = "4D530001-0000-1000-8000-00805F9B34FB";
    public static final String CHAR_CMD_NOTIFY  = "4D530002-0000-1000-8000-00805F9B34FB";
    public static final String CHAR_DATA_WRITE  = "4D530003-0000-1000-8000-00805F9B34FB";
    public static final String CHAR_DEVICE_INFO = "4D530004-0000-1000-8000-00805F9B34FB";
    public static final String CHAR_AUDIO_DATA  = "4D530007-0000-1000-8000-00805F9B34FB";

    public static final String DEVICE_NAME = "K1";
    public static final String CCCD_UUID = "00002902-0000-1000-8000-00805F9B34FB";

    // 心跳/时间同步参数（第 11 节）
    private static final long HEARTBEAT_INTERVAL_MS = 3000;
    private static final long TIME_SYNC_INTERVAL_MS = 60000;

    private static volatile BleManager INSTANCE;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;

    // 缓存的特征
    private BluetoothGattCharacteristic charCmdNotify;
    private BluetoothGattCharacteristic charDataWrite;
    private BluetoothGattCharacteristic charDeviceInfo;
    private BluetoothGattCharacteristic charAudioData;

    private boolean connected = false;
    /** 当前协商到的 MTU（未协商成功时是默认 23，单次写入上限 = mtu - 3） */
    private volatile int mtu = 23;
    /** 是否已因 MTU 不足重试过一次协商，避免死循环 */
    private boolean mtuRetried = false;
    /** 写入失败只提示一次，避免心跳每 3 秒刷屏 */
    private boolean writeErrNotified = false;
    /** 导航/翻译帧的最小 MTU：74 字节帧 + 3 字节 ATT 头 */
    public static final int MIN_NAV_MTU = 77;
    public int getMtu() { return mtu; }
    public boolean canSendLargeFrame() { return mtu >= MIN_NAV_MTU; }

    private boolean subscribedNotify = false;
    private boolean audioSubscribed = false;
    private boolean autoReconnect = true;
    private int heartbeatSeq = 0;
    private boolean isScanning = false;
    /** SCAN_FAILED_ALREADY_STARTED 的自愈重试次数 */
    private int scanRetry = 0;

    // ===================== 回调 =====================
    public interface Listener {
        void onScanFound(BluetoothDevice device, int rssi);
        void onScanFinished();
        void onConnected(String deviceName);
        void onDisconnected();
        void onDeviceInfo(String info);      // DEVICE_INFO JSON
        void onFrame(int frameType, byte[] payload); // Notify 帧
        void onLog(String message);          // 通用日志
        void onError(String message);
    }

    private Listener listener;

    /** 眼镜语音指令回调：与页面级 Listener 分开，避免被各页面 setListener 覆盖 */
    public interface VoiceCommandListener {
        void onVoiceCommand(int cmdId, int confidence);
    }

    private VoiceCommandListener voiceCommandListener;

    public void setVoiceCommandListener(VoiceCommandListener l) { this.voiceCommandListener = l; }

    /** 眼镜麦克风音频帧回调（8kHz / 8bit 有符号 PCM，20ms 一帧，seq 循环 0-65535） */
    public interface AudioFrameListener {
        void onAudioFrame(int seq, byte[] pcm8k);
    }

    private AudioFrameListener audioFrameListener;

    public void setAudioFrameListener(AudioFrameListener l) { this.audioFrameListener = l; }

    private final List<BluetoothDevice> scannedDevices = new ArrayList<>();

    // Android 同一时刻只允许一个 GATT 读写请求，写队列把"写特征/写 CCCD/读特征"串起来
    private interface GattOp { boolean run(); }

    private final java.util.ArrayDeque<GattOp> gattOps = new java.util.ArrayDeque<>();
    private boolean gattBusy = false;
    private int gattToken = 0;
    private final Handler gattHandler = new Handler(Looper.getMainLooper());

    private BleManager(Context context) {
        this.appContext = context.getApplicationContext();
        BluetoothManager bm = (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) {
            bluetoothAdapter = bm.getAdapter();
        }
    }

    public static BleManager getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (BleManager.class) {
                if (INSTANCE == null) {
                    INSTANCE = new BleManager(context);
                }
            }
        }
        return INSTANCE;
    }

    public void setListener(Listener l) { this.listener = l; }
    public boolean isConnected() { return connected; }
    public List<BluetoothDevice> getScannedDevices() { return scannedDevices; }

    // ===================== 扫描 =====================
    @SuppressLint("MissingPermission")
    public void startScan() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            postError("蓝牙未开启");
            return;
        }
        scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            postError("不支持 BLE 扫描");
            return;
        }
        scannedDevices.clear();
        scanRetry = 0;
        isScanning = true;

        // 不在系统层加 Service UUID 过滤：部分固件把服务 UUID 放在扫描响应里，
        // 过滤过严会扫不到；改为回调里按名称 K1 或 Service UUID 双重匹配（协议 12.1）
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();

        scanner.startScan(null, settings, scanCallback);
        postLog("开始扫描 K1 眼镜...");

        // 12 秒后停止扫描
        mainHandler.postDelayed(() -> {
            if (isScanning) stopScan();
        }, 12000);
    }

    public boolean isBluetoothEnabled() {
        return bluetoothAdapter != null && bluetoothAdapter.isEnabled();
    }

    @SuppressLint("MissingPermission")
    public void stopScan() {
        if (scanner != null && isScanning) {
            scanner.stopScan(scanCallback);
            isScanning = false;
            postLog("扫描结束");
            if (listener != null) listener.onScanFinished();
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = device.getName();
            boolean nameMatch = name != null && name.contains(DEVICE_NAME);
            boolean uuidMatch = false;
            if (result.getScanRecord() != null && result.getScanRecord().getServiceUuids() != null) {
                for (android.os.ParcelUuid pu : result.getScanRecord().getServiceUuids()) {
                    if (pu != null && SERVICE_UUID.equalsIgnoreCase(pu.toString())) {
                        uuidMatch = true;
                        break;
                    }
                }
            }
            if (nameMatch || uuidMatch) {
                if (!scannedDevices.contains(device)) {
                    scannedDevices.add(device);
                }
                if (listener != null) {
                    listener.onScanFound(device, result.getRssi());
                }
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            isScanning = false;
            // 1 = SCAN_FAILED_ALREADY_STARTED：系统里还挂着一个扫描，先停掉再重来
            if (errorCode == 1 && scanRetry < 2) {
                scanRetry++;
                postLog("扫描已在进行，重置后重试");
                try {
                    if (scanner != null) scanner.stopScan(this);
                } catch (Exception ignored) {
                }
                mainHandler.postDelayed(() -> {
                    if (!connected) startScan();
                }, 700);
                return;
            }
            postError("扫描失败，错误码 " + errorCode);
        }
    };

    // ===================== 连接 =====================
    @SuppressLint("MissingPermission")
    public void connect(BluetoothDevice device) {
        disconnect();
        autoReconnect = true;
        postLog("正在连接 " + (device.getName() != null ? device.getName() : device.getAddress()) + " ...");
        gatt = device.connectGatt(appContext, false, gattCallback);
    }

    @SuppressLint("MissingPermission")
    public void disconnect() {
        autoReconnect = false;
        stopHeartbeat();
        if (gatt != null) {
            gatt.close();
            gatt = null;
        }
        connected = false;
        subscribedNotify = false;
        audioSubscribed = false;
        mtu = 23;
        mtuRetried = false;
        writeErrNotified = false;
        gattOps.clear();
        gattBusy = false;
        gattToken++;
        charCmdNotify = null;
        charDataWrite = null;
        charDeviceInfo = null;
        charAudioData = null;
        postLog("已断开连接");
        if (listener != null) listener.onDisconnected();
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true;
                mtu = 23;
                mtuRetried = false;
                writeErrNotified = false;
                postLog("已连接，协商 MTU 并发现服务...");
                // 协议第 1 节：MTU 247
                g.requestMtu(247);
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false;
                subscribedNotify = false;
                audioSubscribed = false;
                mtu = 23;
                mtuRetried = false;
                writeErrNotified = false;
                gattOps.clear();
                gattBusy = false;
                gattToken++;
                postLog("连接断开");
                if (listener != null) listener.onDisconnected();
                if (autoReconnect && gatt != null) {
                    postLog("5 秒后自动重连...");
                    mainHandler.postDelayed(() -> {
                        if (autoReconnect && gatt != null) {
                            gatt.connect();
                        }
                    }, 5000);
                }
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                postError("服务发现失败，状态 " + status);
                return;
            }
            BluetoothGattService service = g.getService(java.util.UUID.fromString(SERVICE_UUID));
            if (service == null) {
                postError("未找到服务 4D530001，请在手机蓝牙设置中忽略设备后重连（GATT 缓存）");
                return;
            }
            charCmdNotify  = service.getCharacteristic(java.util.UUID.fromString(CHAR_CMD_NOTIFY));
            charDataWrite  = service.getCharacteristic(java.util.UUID.fromString(CHAR_DATA_WRITE));
            charDeviceInfo = service.getCharacteristic(java.util.UUID.fromString(CHAR_DEVICE_INFO));
            charAudioData  = service.getCharacteristic(java.util.UUID.fromString(CHAR_AUDIO_DATA));
            postLog("服务发现完成");
            // 订阅 CMD_NOTIFY CCCD（与其他 GATT 请求一起排队，避免互相打断）
            if (charCmdNotify != null) {
                g.setCharacteristicNotification(charCmdNotify, true);
                enqueue(() -> {
                    BluetoothGattDescriptor cccd = charCmdNotify.getDescriptor(
                            java.util.UUID.fromString(CCCD_UUID));
                    if (cccd == null) return false;
                    cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    return gatt.writeDescriptor(cccd);
                });
            }
            // 读设备信息
            if (charDeviceInfo != null) {
                enqueue(() -> gatt.readCharacteristic(charDeviceInfo));
            }
            // 时间同步：连接后立即一次（第 12 节第 8 条）
            sendTimeSync();
            startHeartbeat();
            if (listener != null) {
                listener.onConnected("K1");
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            finishOp();
            if (status != BluetoothGatt.GATT_SUCCESS) {
                postError("CCCD 写入失败，状态 " + status);
                return;
            }
            if (descriptor.getCharacteristic() == charAudioData) {
                audioSubscribed = true;
                postLog("已订阅眼镜音频流 (4D530007)");
            } else if (descriptor.getCharacteristic() == charCmdNotify) {
                subscribedNotify = true;
                postLog("已订阅指令通知 (4D530002)");
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic characteristic, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.e(TAG, "写入状态异常: " + status);
                if (!writeErrNotified) {
                    writeErrNotified = true;
                    postError("蓝牙写入失败（status=" + status + "），请断开后重新连接眼镜");
                }
            } else {
                writeErrNotified = false;
            }
            finishOp();
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            BleManager.this.mtu = mtu;
            if (mtu >= MIN_NAV_MTU) {
                mtuRetried = false;
                postLog("MTU 协商完成: " + mtu);
                return;
            }
            if (!mtuRetried) {
                mtuRetried = true;
                postLog("MTU 只有 " + mtu + "（导航帧需要 ≥" + MIN_NAV_MTU + "），重试一次协商");
                try { g.requestMtu(247); } catch (Exception ignore) { }
            } else {
                postError("本机蓝牙 MTU 上限为 " + mtu + " 字节，不足 " + MIN_NAV_MTU
                        + "，导航/翻译帧无法下发。请重启蓝牙后重连，或换一台手机。");
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic characteristic, int status) {
            finishOp();
            if (status == BluetoothGatt.GATT_SUCCESS && characteristic == charDeviceInfo) {
                byte[] value = characteristic.getValue();
                if (value != null && value.length > 0) {
                    String info = new String(value, java.nio.charset.StandardCharsets.UTF_8);
                    postLog("设备信息: " + info);
                    if (listener != null) listener.onDeviceInfo(info);
                }
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic) {
            byte[] value = characteristic.getValue();
            if (value == null || value.length == 0) return;
            int frameType = R1Protocol.parseFrameType(value);
            if (frameType < 0) {
                postLog("收到非法帧: " + R1Protocol.toHexString(value));
                return;
            }
            byte[] payload = R1Protocol.getPayload(value);

            // 语音指令走独立回调：即使当前页面没有注册 Listener 也能收到（0x01：cmd_id + confidence + ts）
            if (frameType == R1Protocol.FT_VOICE_CMD && payload.length >= 1
                    && voiceCommandListener != null) {
                voiceCommandListener.onVoiceCommand(payload[0] & 0xFF,
                        payload.length >= 2 ? payload[1] & 0xFF : 0);
            }

            // 音频流走独立回调（0x40：seq LE u16 + 160B 8bit 有符号 PCM），50 帧/秒不能打日志
            if (frameType == R1Protocol.FT_AUDIO_DATA && audioFrameListener != null && payload.length >= 2) {
                int seq = (payload[0] & 0xFF) | ((payload[1] & 0xFF) << 8);
                byte[] pcm = new byte[payload.length - 2];
                System.arraycopy(payload, 2, pcm, 0, pcm.length);
                audioFrameListener.onAudioFrame(seq, pcm);
            }

            if (listener != null) listener.onFrame(frameType, payload);
            logNotifyFrame(frameType, payload);
        }
    };

    // ===================== 发送 =====================

    /**
     * GATT 操作串行队列：没有它，连续两笔写必丢一笔（比如切屏帧和 ACK 同时发，
     * 或刚发完切屏就写音频 CCCD）。
     */
    private void enqueue(GattOp op) {
        gattOps.add(op);
        pump();
    }

    private void pump() {
        if (gattBusy || gattOps.isEmpty()) return;
        if (gatt == null || !connected) {
            gattOps.clear();
            return;
        }
        gattBusy = true;
        final int token = ++gattToken;
        GattOp op = gattOps.peek();
        boolean accepted;
        try {
            accepted = op.run();
        } catch (Exception e) {
            Log.e(TAG, "GATT 操作异常", e);
            accepted = false;
        }
        if (!accepted) {
            gattOps.poll();
            gattBusy = false;
            gattHandler.postDelayed(this::pump, 80);
            return;
        }
        // 兜底：某些特征/系统不回调时强制推进，防止队列卡死
        gattHandler.postDelayed(() -> {
            if (token == gattToken && gattBusy) {
                Log.e(TAG, "GATT 操作超时，强制推进");
                gattOps.poll();
                gattBusy = false;
                pump();
            }
        }, 1500);
    }

    /** 由 onCharacteristicWrite / onDescriptorWrite / onCharacteristicRead 回调推进队列 */
    private void finishOp() {
        gattToken++;
        gattBusy = false;
        gattOps.poll();
        pump();
    }

    @SuppressLint("MissingPermission")
    public boolean sendFrame(byte[] frame) {
        if (!connected || charDataWrite == null) {
            postLog("未连接眼镜，无法发送");
            return false;
        }
        // 大帧保护：74 字节的导航帧/翻译帧超过当前 MTU 时，系统会直接写失败且没有回执，
        // 这里提前拦下来并给出明确原因，避免"App 显示已同步、眼镜却没反应"。
        if (frame.length + 3 > mtu) {
            Log.e(TAG, "帧超长未发送: " + frame.length + "B, mtu=" + mtu);
            if (!mtuRetried && gatt != null) {
                mtuRetried = true;
                postError("当前蓝牙 MTU=" + mtu + "，不足以发送 " + frame.length + " 字节帧，正在重试协商…");
                try { gatt.requestMtu(247); } catch (Exception ignore) { }
            } else {
                postError("本机蓝牙不支持大包传输：MTU=" + mtu + "，需要 ≥" + (frame.length + 3)
                        + " 字节。导航/翻译数据无法下发到眼镜。");
            }
            return false;
        }
        postLog("→ 发送 " + R1Protocol.toHexString(frame));
        enqueue(() -> {
            BluetoothGattCharacteristic c = charDataWrite;
            if (c == null) return false;
            c.setValue(frame);
            c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            return gatt.writeCharacteristic(c);
        });
        return true;
    }

    /** 发送导航数据（0x10） */
    public boolean sendNavData(int navAction, int speedKmh, long remainDistanceM,
                               int remainTimeS, int nextDistM, String roadName) {
        byte[] frame = R1Protocol.buildNavData(navAction, speedKmh, remainDistanceM,
                remainTimeS, nextDistM, roadName);
        return sendFrame(frame);
    }

    /** 发送翻译结果（0x15）：src \0 dst */
    public boolean sendTranslateText(String src, String dst) {
        byte[] frame = R1Protocol.buildTranslateText(src, dst);
        return sendFrame(frame);
    }

    /** 发送控制指令（0x12） */
    public boolean sendControlCmd(int cmd, int value) {
        byte[] frame = R1Protocol.buildControlCmd(cmd, value);
        return sendFrame(frame);
    }

    /** 切屏（0x12 + cmd=0xFF）：让眼镜跟进手机当前所在的页面 */
    public boolean switchScreen(int screenId) {
        return sendControlCmd(R1Protocol.CMD_SCREEN_SWITCH, screenId);
    }

    /**
     * 订阅 / 取消订阅眼镜麦克风音频流（4D530007）
     *
     * 协议第 8 节：按需发流，只有 APP 把 CCCD 写成 0x0001 后固件才推 0x40 音频帧；
     * 连接建立时默认不推。
     */
    @SuppressLint("MissingPermission")
    public boolean subscribeAudio(boolean enable) {
        if (!connected || gatt == null || charAudioData == null) {
            postLog("音频订阅失败：未连接或 4D530007 不存在");
            return false;
        }
        gatt.setCharacteristicNotification(charAudioData, enable);
        audioSubscribed = enable;
        postLog(enable ? "已请求订阅眼镜音频流" : "已请求取消订阅眼镜音频流");
        enqueue(() -> {
            BluetoothGattDescriptor cccd = charAudioData.getDescriptor(
                    java.util.UUID.fromString(CCCD_UUID));
            if (cccd == null) {
                postError("音频 CCCD 不存在");
                return false;
            }
            cccd.setValue(enable
                    ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE);
            return gatt.writeDescriptor(cccd);
        });
        return true;
    }

    /** 发送 AI 人声识别文字（0x16） */
    public boolean sendAiHumanText(String text) {
        byte[] frame = R1Protocol.buildAiHumanText(text);
        return sendFrame(frame);
    }

    /** 发送 AI 回复文字（0x17） */
    public boolean sendAiReplyText(String text) {
        byte[] frame = R1Protocol.buildAiReplyText(text);
        return sendFrame(frame);
    }

    /** 发送消息通知（0x11） */
    public boolean sendMessage(int msgType, int callState, String sender, String summary) {
        byte[] frame = R1Protocol.buildMessage(msgType, callState, sender, summary);
        return sendFrame(frame);
    }

    /** 发送转录结果（0x1A） */
    public boolean sendTranscribeText(String speaker, String text) {
        byte[] frame = R1Protocol.buildTranscribeText(speaker, text);
        return sendFrame(frame);
    }

    /** 发送提词器文字（0x1B） */
    public boolean sendTeleprompterText(String text) {
        byte[] frame = R1Protocol.buildTeleprompterText(text);
        return sendFrame(frame);
    }

    /** 发送时间同步（0x14） */
    public void sendTimeSync() {
        long epoch = System.currentTimeMillis() / 1000;
        byte[] frame = R1Protocol.buildTimeSync(epoch);
        sendFrame(frame);
    }

    /** 发送心跳 Ping（0x20） */
    public void sendHeartbeatPing() {
        heartbeatSeq = (heartbeatSeq + 1) & 0xFFFF;
        byte[] frame = R1Protocol.buildHeartbeat(false, heartbeatSeq);
        sendFrame(frame);
    }

    // ===================== 心跳/时间同步定时器 =====================
    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (connected) {
                sendHeartbeatPing();
                mainHandler.postDelayed(this, HEARTBEAT_INTERVAL_MS);
            }
        }
    };

    private final Runnable timeSyncRunnable = new Runnable() {
        @Override
        public void run() {
            if (connected) {
                sendTimeSync();
                mainHandler.postDelayed(this, TIME_SYNC_INTERVAL_MS);
            }
        }
    };

    private void startHeartbeat() {
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.removeCallbacks(timeSyncRunnable);
        mainHandler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_MS);
        mainHandler.postDelayed(timeSyncRunnable, TIME_SYNC_INTERVAL_MS);
    }

    private void stopHeartbeat() {
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.removeCallbacks(timeSyncRunnable);
    }

    // ===================== Notify 日志 =====================
    private void logNotifyFrame(int frameType, byte[] payload) {
        switch (frameType) {
            case R1Protocol.FT_VOICE_CMD: {
                // 5.1 语音指令：cmd_id + confidence + timestamp_ms(LE u32)
                // 先把原始字节打出来，固件长度/格式不对时也能看到，不至于"什么都没收到"
                postLog("← 语音指令帧 " + payload.length + "B: " + R1Protocol.toHexString(payload));
                if (payload.length >= 6) {
                    int cmdId = payload[0] & 0xFF;
                    int conf = payload[1] & 0xFF;
                    long ts = (payload[2] & 0xFFL) | ((payload[3] & 0xFFL) << 8)
                            | ((payload[4] & 0xFFL) << 16) | ((payload[5] & 0xFFL) << 24);
                    postLog("← 语音指令: " + R1Protocol.voiceCmdName(cmdId)
                            + " 置信度=" + conf + "% ts=" + ts);
                }
                break;
            }
            case R1Protocol.FT_DEVICE_STATUS: {
                // 5.2 设备状态：battery/charging/mode/conn_state/uptime
                if (payload.length >= 8) {
                    int battery = payload[0] & 0xFF;
                    int charging = payload[1] & 0xFF;
                    int mode = payload[2] & 0xFF;
                    int conn = payload[3] & 0xFF;
                    long uptime = (payload[4] & 0xFFL) | ((payload[5] & 0xFFL) << 8)
                            | ((payload[6] & 0xFFL) << 16) | ((payload[7] & 0xFFL) << 24);
                    String modeName;
                    switch (mode) {
                        case 0: modeName = "待机"; break;
                        case 1: modeName = "导航"; break;
                        case 2: modeName = "通话"; break;
                        case 3: modeName = "免打扰"; break;
                        case 4: modeName = "OTA"; break;
                        default: modeName = "未知";
                    }
                    postLog("← 设备状态: 电量" + battery + "% " + (charging == 1 ? "充电中" : "放电")
                            + " 模式=" + modeName + " 连接=" + (conn == 0 ? "已连接" : conn == 1 ? "已断连" : "重连中")
                            + " 运行" + uptime + "s");
                }
                break;
            }
            case R1Protocol.FT_ACK: {
                // 5.3 ACK：ack_code + ack_frame_type
                if (payload.length >= 2) {
                    int code = payload[0] & 0xFF;
                    int ft = payload[1] & 0xFF;
                    String codeName;
                    switch (code) {
                        case 0: codeName = "OK"; break;
                        case 1: codeName = "CRC错"; break;
                        case 2: codeName = "忙"; break;
                        case 3: codeName = "无效"; break;
                        case 4: codeName = "缓冲区满"; break;
                        default: codeName = "未知";
                    }
                    postLog("← ACK: " + codeName + " 确认帧 0x" + Integer.toHexString(ft));
                }
                break;
            }
            case R1Protocol.FT_HEARTBEAT: {
                // 心跳：is_pong + seq
                if (payload.length >= 3) {
                    int pong = payload[0] & 0xFF;
                    int seq = (payload[1] & 0xFF) | ((payload[2] & 0xFF) << 8);
                    postLog("← 心跳 " + (pong == 1 ? "Pong" : "Ping") + " seq=" + seq);
                }
                break;
            }
            case R1Protocol.FT_DELIVERY_STATE: {
                if (payload.length >= 1) {
                    String[] states = {"接单", "取餐中", "送餐中", "订单完成"};
                    int s = payload[0] & 0xFF;
                    postLog("← 外卖状态: " + (s < 4 ? states[s] : "未知"));
                }
                break;
            }
            case R1Protocol.FT_AUDIO_DATA: {
                // 50 帧/秒，日志会刷爆，这里不打印（数据已走 AudioFrameListener）
                break;
            }
            default:
                postLog("← 帧 0x" + Integer.toHexString(frameType) + " (" + payload.length + "B)");
        }
    }

    // ===================== 工具 =====================
    private void postLog(String msg) {
        Log.d(TAG, msg);
        if (listener != null) listener.onLog(msg);
    }

    private void postError(String msg) {
        Log.e(TAG, msg);
        if (listener != null) listener.onError(msg);
    }
}
