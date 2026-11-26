package utils;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;

import com.app.glassesApp.AiAssistantActivity;
import com.app.glassesApp.NavigationActivity;
import com.app.glassesApp.TranscribeActivity;
import com.app.glassesApp.TranslateActivity;

import java.lang.ref.WeakReference;

/**
 * 眼镜语音指令 → 手机动作的全局路由
 *
 * 眼镜识别到语音后发 0x01（VOICE_CMD：cmd_id + confidence + timestamp），
 * 手机按协议 6.3 用 CONTROL_CMD 0x09 把指令 ID 回传确认，再执行对应动作。
 *
 * 之所以做成全局的：BleManager.Listener 只有一个位置，各页面 onCreate 都会 setListener，
 * 谁也不该独占语音指令。这里用独立回调 + 记录当前前台 Activity 来跳转/关闭页面。
 */
public final class VoiceCommandRouter {

    private static final String TAG = "VoiceCommandRouter";

    // 协议 5.1 指令 ID
    public static final int VC_ANSWER_CALL      = 0x01;
    public static final int VC_HANGUP_CALL      = 0x02;
    public static final int VC_OPEN_NAV         = 0x03;
    public static final int VC_CLOSE_NAV        = 0x04;
    public static final int VC_PAUSE           = 0x05;
    public static final int VC_RESUME          = 0x06;
    public static final int VC_OPEN_TRANSCRIBE  = 0x07;
    public static final int VC_CLOSE_TRANSCRIBE = 0x08;
    public static final int VC_OPEN_TRANSLATE   = 0x09;
    public static final int VC_CLOSE_TRANSLATE  = 0x0A;
    public static final int VC_WAKE_WORD       = 0x0B;
    public static final int VC_OPEN_NOTIFY     = 0x0C;
    public static final int VC_CLEAR_NOTIFY    = 0x0D;
    public static final int VC_OPEN_DELIVERY   = 0x0E;
    public static final int VC_END_DELIVERY    = 0x0F;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> currentActivity = new WeakReference<>(null);
    private static Context appContext;
    private static boolean installed = false;

    private VoiceCommandRouter() {
    }

    /** 在 Application.onCreate 里调用一次 */
    public static void install(Application app) {
        if (installed) return;
        installed = true;
        appContext = app.getApplicationContext();

        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
                currentActivity = new WeakReference<>(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                Activity cur = currentActivity.get();
                if (cur == activity) {
                    currentActivity = new WeakReference<>(null);
                }
            }
        });

        BleManager.getInstance(app).setVoiceCommandListener((cmdId, confidence) -> {
            Log.d(TAG, "收到语音指令 0x" + Integer.toHexString(cmdId) + " 置信度=" + confidence);
            // BLE 回调线程 → 切主线程再动 UI
            MAIN.post(() -> handle(cmdId, confidence));
        });
    }

    /** 分发一条语音指令（主线程） */
    public static void handle(int cmdId, int confidence) {
        BleManager ble = BleManager.getInstance(appContext);

        // 协议 6.3：收到语音指令后回传执行确认（0x12, cmd=0x09, value=指令 ID）
        ble.sendControlCmd(R1Protocol.CMD_VOICE_ACK, cmdId);

        switch (cmdId) {
            case VC_OPEN_NAV:
                open(NavigationActivity.class);
                break;
            case VC_CLOSE_NAV:
                closeIfCurrent(NavigationActivity.class);
                break;
            case VC_OPEN_TRANSCRIBE:
                open(TranscribeActivity.class);
                break;
            case VC_CLOSE_TRANSCRIBE:
                closeIfCurrent(TranscribeActivity.class);
                break;
            case VC_OPEN_TRANSLATE:
                // 进翻译页并开始听眼镜麦克风，成句后自动翻译、0x15 回传
                open(TranslateActivity.class, TranslateActivity.EXTRA_VOICE_MODE);
                break;
            case VC_CLOSE_TRANSLATE:
                closeIfCurrent(TranslateActivity.class);
                break;
            case VC_OPEN_DELIVERY:
                // 外卖订单页还没做，先回到主界面
                open(com.app.glassesApp.MainActivity.class);
                break;
            case VC_END_DELIVERY:
            case VC_CLEAR_NOTIFY:
                // 没有对应业务页，统一退回主界面
                closeIfCurrent(com.app.glassesApp.TodoActivity.class);
                open(com.app.glassesApp.MainActivity.class);
                break;
            case VC_PAUSE:
                mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
                break;
            case VC_RESUME:
                mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
                break;
            case VC_ANSWER_CALL:
            case VC_HANGUP_CALL:
                callAction(cmdId == VC_ANSWER_CALL);
                break;
            case VC_WAKE_WORD:
                // "Hi Diri" 唤醒 AI 助手（眼镜同步切到 AI 屏）
                open(AiAssistantActivity.class);
                break;
            case VC_OPEN_NOTIFY:
                // 协议没有"打开待办"指令，通知类交给待办页
                open(com.app.glassesApp.TodoActivity.class);
                break;
            default:
                Log.d(TAG, "暂不处理的语音指令 0x" + Integer.toHexString(cmdId));
        }
    }

    // ===================== 页面动作 =====================

    private static void open(Class<?> target) {
        open(target, null);
    }

    /**
     * @param voiceExtraKey 非空时给 Intent 带上这个布尔 extra（翻译页据此开"听眼镜说话"模式）
     */
    private static void open(Class<?> target, String voiceExtraKey) {
        Activity cur = currentActivity.get();
        if (cur != null && cur.getClass() == target) {
            return;  // 已经在这个页面，不重复打开
        }
        try {
            Context from = cur != null ? cur : appContext;
            Intent intent = new Intent(from, target);
            if (voiceExtraKey != null) {
                intent.putExtra(voiceExtraKey, true);
            }
            if (cur == null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                Log.d(TAG, "App 在后台，需要「后台弹出界面」权限才能拉起 " + target.getSimpleName());
            }
            from.startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "打开页面失败: " + target.getSimpleName(), e);
        }
    }

    private static void closeIfCurrent(Class<?> target) {
        Activity cur = currentActivity.get();
        if (cur != null && cur.getClass() == target) {
            cur.finish();
        }
    }

    private static void mediaKey(int keyCode) {
        try {
            AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        } catch (Exception e) {
            Log.e(TAG, "媒体键派发失败", e);
        }
    }

    /**
     * 接听 / 挂断。Android 8+ 的 acceptRingingCall 需要 ANSWER_PHONE_CALLS 运行时权限，
     * 没权限时只记日志，不影响其它指令。
     */
    private static void callAction(boolean accept) {
        try {
            Object tm = appContext.getSystemService(Context.TELECOM_SERVICE);
            if (tm instanceof android.telecom.TelecomManager) {
                android.telecom.TelecomManager telecom = (android.telecom.TelecomManager) tm;
                if (accept) {
                    telecom.acceptRingingCall();
                } else {
                    telecom.endCall();
                }
            }
        } catch (SecurityException e) {
            Log.e(TAG, "电话操作缺少 ANSWER_PHONE_CALLS 权限", e);
        } catch (Exception e) {
            Log.e(TAG, "电话操作失败", e);
        }
    }
}
