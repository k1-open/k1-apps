package utils;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.util.ArrayList;

/**
 * 手机麦克风语音控制（兜底方案）
 *
 * 眼镜的 0x01 语音指令在当前固件（fw 0.1.0）里不上报，所以这里改用手机自己听：
 * 系统 ASR（小米 AsrService）持续监听短句，命中"打开导航 / 打开翻译 / 打开待办"等
 * 关键词后直接复用 VoiceCommandRouter，页面动作和眼镜切屏完全一致。
 *
 * 说完一句就自动重启监听，形成"不按住就能说"的闭环。
 */
public final class PhoneVoiceCommand {

    private static final String TAG = "PhoneVoiceCommand";

    private static final Handler H = new Handler(Looper.getMainLooper());

    private static SpeechRecognizer recognizer;
    private static Context ctx;
    private static boolean running;

    /** 同一条指令 3 秒内只执行一次，避免部分结果和最终结果重复触发 */
    private static String lastText = "";
    private static long lastAt;
    /** 连续出错时的退避，避免每 0.5s 重启一次把电和识别服务都耗死 */
    private static int failCount;
    /** 已发出 startListening、还在等回调；防止两次重启撞在一起触发 ERROR_CLIENT */
    private static boolean requested;

    private static final Runnable RESTART = new Runnable() {
        @Override
        public void run() {
            requested = false;
            if (!running) return;
            if (recognizer == null) create();
            else listen();
        }
    };

    private PhoneVoiceCommand() {
    }

    public static boolean isAvailable(Context c) {
        try {
            return SpeechRecognizer.isRecognitionAvailable(c);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isRunning() {
        return running;
    }

    /** 开始持续监听（调用方保证已拿到 RECORD_AUDIO 权限） */
    public static void start(Context context) {
        ctx = context.getApplicationContext();
        if (running) return;
        if (!isAvailable(ctx)) {
            Log.w(TAG, "系统没有可用的语音识别服务，手机语音控制不可用");
            return;
        }
        running = true;
        failCount = 0;
        H.post(PhoneVoiceCommand::create);
        Log.d(TAG, "手机语音控制已开启");
    }

    public static void stop() {
        running = false;
        requested = false;
        H.removeCallbacks(RESTART);
        H.post(() -> {
            if (recognizer != null) {
                try {
                    recognizer.cancel();
                    recognizer.destroy();
                } catch (Exception ignored) {
                }
                recognizer = null;
            }
            Log.d(TAG, "手机语音控制已关闭");
        });
    }

    private static void create() {
        if (!running) return;
        if (recognizer != null) {
            listen();
            return;
        }
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
        } catch (Exception e) {
            Log.e(TAG, "创建识别器失败", e);
            running = false;
            return;
        }
        recognizer.setRecognitionListener(LISTENER);
        listen();
    }

    private static void listen() {
        if (!running || recognizer == null) return;
        if (requested) return;
        requested = true;
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            Log.e(TAG, "startListening 失败", e);
            requested = false;
            scheduleRestart(1500);
        }
        // 兜底：某些实现不回 onReadyForSpeech，3 秒后解锁，避免卡死在 requested
        H.postDelayed(() -> requested = false, 3000);
    }

    private static void scheduleRestart(int delayMs) {
        if (!running) return;
        H.removeCallbacks(RESTART);
        H.postDelayed(RESTART, delayMs);
    }

    private static final RecognitionListener LISTENER = new RecognitionListener() {
        @Override
        public void onReadyForSpeech(Bundle params) {
            failCount = 0;
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onError(int error) {
            requested = false;
            String name;
            switch (error) {
                case SpeechRecognizer.ERROR_AUDIO: name = "录音出错"; break;
                case SpeechRecognizer.ERROR_CLIENT: name = "客户端错误"; break;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: name = "缺少录音权限"; break;
                case SpeechRecognizer.ERROR_NETWORK: name = "网络错误"; break;
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: name = "网络超时"; break;
                case SpeechRecognizer.ERROR_NO_MATCH: name = "没听清"; break;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: name = "识别服务忙"; break;
                case SpeechRecognizer.ERROR_SERVER: name = "服务端错误"; break;
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: name = "没检测到说话"; break;
                default: name = "错误 " + error;
            }
            // 没听清/没说话/会话被客户端打断都算正常静默，不计失败、不打日志刷屏
            boolean normal = error == SpeechRecognizer.ERROR_NO_MATCH
                    || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    || error == SpeechRecognizer.ERROR_CLIENT;
            if (!normal) {
                Log.d(TAG, "识别中断: " + name);
                failCount++;
            }
            int delay = normal ? 600 : 500 + Math.min(failCount, 6) * 500;
            scheduleRestart(delay);
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            handleBundle(partialResults, "部分");
        }

        @Override
        public void onResults(Bundle results) {
            requested = false;
            handleBundle(results, "最终");
            scheduleRestart(400);
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    };

    private static void handleBundle(Bundle bundle, String tag) {
        if (bundle == null) return;
        ArrayList<String> list = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (list == null || list.isEmpty()) return;
        for (int i = 0; i < Math.min(list.size(), 3); i++) {
            String text = list.get(i);
            if (text == null) continue;
            int cmd = mapText(text);
            if (cmd != 0) {
                if (isDuplicate(text)) continue;
                Log.d(TAG, tag + "识别「" + text + "」→ 指令 0x" + Integer.toHexString(cmd));
                VoiceCommandRouter.handle(cmd, 100);
                return;
            }
        }
    }

    private static boolean isDuplicate(String text) {
        long now = System.currentTimeMillis();
        if (text.equals(lastText) && now - lastAt < 3000) return true;
        lastText = text;
        lastAt = now;
        return false;
    }

    /**
     * 文本 → 协议指令 ID。只认短句，长句当作普通说话放过，避免误触发页面跳转。
     */
    static int mapText(String raw) {
        if (raw == null) return 0;
        String t = raw.replaceAll("[\\s,，。.!！?？、：:；;]", "");
        if (t.isEmpty() || t.length() > 16) return 0;

        boolean close = t.contains("关闭") || t.contains("关掉") || t.contains("退出")
                || t.contains("停止") || t.contains("结束");

        if (t.contains("结束配送")) return VoiceCommandRouter.VC_END_DELIVERY;
        if (t.contains("清除通知") || t.contains("清通知") || t.contains("清理通知")) {
            return VoiceCommandRouter.VC_CLEAR_NOTIFY;
        }
        if (t.contains("导航")) {
            return close ? VoiceCommandRouter.VC_CLOSE_NAV : VoiceCommandRouter.VC_OPEN_NAV;
        }
        if (t.contains("翻译")) {
            return close ? VoiceCommandRouter.VC_CLOSE_TRANSLATE : VoiceCommandRouter.VC_OPEN_TRANSLATE;
        }
        if (t.contains("转录") || t.contains("转写") || t.contains("记录")) {
            return close ? VoiceCommandRouter.VC_CLOSE_TRANSCRIBE : VoiceCommandRouter.VC_OPEN_TRANSCRIBE;
        }
        if (t.contains("待办") || t.contains("通知")) {
            return VoiceCommandRouter.VC_OPEN_NOTIFY;
        }
        if (t.contains("助手") || t.contains("AI") || t.contains("ai") || t.contains("艾助手")) {
            return VoiceCommandRouter.VC_WAKE_WORD;
        }
        if (t.contains("配送")) {
            return close ? VoiceCommandRouter.VC_END_DELIVERY : VoiceCommandRouter.VC_OPEN_DELIVERY;
        }
        if (t.contains("暂停")) return VoiceCommandRouter.VC_PAUSE;
        if (t.contains("继续") || t.contains("播放")) return VoiceCommandRouter.VC_RESUME;
        return 0;
    }
}
