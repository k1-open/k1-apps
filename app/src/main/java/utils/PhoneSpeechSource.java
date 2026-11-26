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
 * 手机麦克风连续听写。
 *
 * 只负责"把听到的话变成文本"，不做任何指令映射 —— 翻译页用它实现
 * "进页面不用点，直接说「翻译 今天天气怎么样」"。
 * 与 PhoneVoiceCommand 不能同时跑（都占麦克风），切换时先 stop 另一个。
 */
public final class PhoneSpeechSource {

    private static final String TAG = "PhoneSpeech";

    public interface Listener {
        void onText(String text);
    }

    private static final Handler H = new Handler(Looper.getMainLooper());

    private static SpeechRecognizer sr;
    private static Context ctx;
    private static boolean running;
    private static boolean requested;
    private static int failCount;
    private static Listener listener;

    private static final Runnable RESTART = new Runnable() {
        @Override
        public void run() {
            requested = false;
            if (!running) return;
            if (sr == null) create();
            else listen();
        }
    };

    private PhoneSpeechSource() {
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

    public static void start(Context context, Listener l) {
        ctx = context.getApplicationContext();
        listener = l;
        if (running) return;
        if (!isAvailable(ctx)) {
            Log.w(TAG, "系统没有语音识别服务");
            return;
        }
        running = true;
        failCount = 0;
        H.post(PhoneSpeechSource::create);
        Log.d(TAG, "连续听写已开启");
    }

    public static void stop() {
        running = false;
        requested = false;
        H.removeCallbacks(RESTART);
        H.post(() -> {
            if (sr != null) {
                try {
                    sr.cancel();
                    sr.destroy();
                } catch (Exception ignored) {
                }
                sr = null;
            }
        });
        Log.d(TAG, "连续听写已关闭");
    }

    private static void create() {
        if (!running) return;
        if (sr != null) {
            listen();
            return;
        }
        try {
            sr = SpeechRecognizer.createSpeechRecognizer(ctx);
        } catch (Exception e) {
            Log.e(TAG, "创建识别器失败", e);
            running = false;
            return;
        }
        sr.setRecognitionListener(LISTENER);
        listen();
    }

    private static void listen() {
        if (!running || sr == null) return;
        if (requested) return;
        requested = true;
        Intent it = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN");
        it.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        it.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            sr.startListening(it);
        } catch (Exception e) {
            Log.e(TAG, "startListening 失败", e);
            requested = false;
            scheduleRestart(1500);
            return;
        }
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
            boolean normal = error == SpeechRecognizer.ERROR_NO_MATCH
                    || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    || error == SpeechRecognizer.ERROR_CLIENT;
            if (!normal) {
                Log.d(TAG, "识别中断: " + error);
                failCount++;
            }
            scheduleRestart(normal ? 600 : 500 + Math.min(failCount, 6) * 500);
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            // 只在最终结果里触发，避免半句话就翻译
        }

        @Override
        public void onResults(Bundle results) {
            requested = false;
            if (results != null && listener != null) {
                ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list != null) {
                    for (int i = 0; i < Math.min(list.size(), 3); i++) {
                        String t = list.get(i);
                        if (t != null && !t.trim().isEmpty()) {
                            listener.onText(t.trim());
                            break;
                        }
                    }
                }
            }
            scheduleRestart(400);
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    };
}
