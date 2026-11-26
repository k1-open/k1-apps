package com.app.glassesApp;

import android.bluetooth.BluetoothDevice;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import java.util.regex.Pattern;

import utils.BaiduTranslateApi;
import utils.BleManager;
import utils.PhoneSpeechSource;
import utils.PhoneVoiceCommand;
import utils.R1Protocol;

/**
 * 翻译页
 *
 * 进入页面即开始用手机麦克风连续听写，说「翻译 今天天气怎么样」就自动
 * 剥掉触发词、翻译并回传眼镜（0x15）。眼镜的 0x40 音频在 fw 0.1.0 上是
 * 无效锯齿数据，所以这里不再订阅眼镜音频，只当显示终端用。
 */
public class TranslateActivity extends AppCompatActivity {

    /** 从眼镜语音指令进来时带上（保留兼容，当前不再据此启动眼镜音频） */
    public static final String EXTRA_VOICE_MODE = "extra_voice_mode";

    private EditText etSourceText;
    private TextView tvResult;
    private TextView tvSourceLang;
    private TextView tvTargetLang;
    private TextView tvBleState;

    // 当前语言方向：true = 中->英，false = 英->中
    private boolean zhToEn = true;

    /** 离开页面时是否需要把主界面的"手机语音控制"恢复回去 */
    private boolean restoreVoiceCommand;

    private String lastText = "";
    private long lastTextAt;

    /** 仅 debug 包：adb 注入一句话，验证"翻译→0x15→眼镜显示"这一段 */
    private android.content.BroadcastReceiver debugTextReceiver;

    private static final Pattern HAS_ZH = Pattern.compile("[\\u4e00-\\u9fa5]");

    /** 触发词：只有说到这些才翻译，避免把环境闲聊全翻一遍（长词优先） */
    private static final String[] TRIGGERS = {
            "请帮忙翻译", "帮我翻译一下", "帮我翻译", "翻译成英文", "翻译成中文",
            "用英文怎么说", "用英语怎么说", "翻译一下", "英文怎么说", "翻译"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_translate);
        utils.WindowInsetsUtil.applySystemBars(this, R.id.translateRoot);

        etSourceText = findViewById(R.id.etSourceText);
        tvResult = findViewById(R.id.tvResult);
        tvSourceLang = findViewById(R.id.tvSourceLang);
        tvTargetLang = findViewById(R.id.tvTargetLang);
        tvBleState = findViewById(R.id.tvBleState);
        TextView tvSwapLang = findViewById(R.id.tvSwapLang);
        Button btnTranslate = findViewById(R.id.btnTranslate);
        TextView btnBack = findViewById(R.id.btnBack);

        btnBack.setOnClickListener(v -> finish());

        tvSwapLang.setOnClickListener(v -> {
            zhToEn = !zhToEn;
            refreshLangLabel();
            tvResult.setVisibility(View.INVISIBLE);
        });

        btnTranslate.setOnClickListener(v -> {
            String source = etSourceText.getText().toString().trim();
            if (source.isEmpty()) {
                Toast.makeText(this, R.string.hint_source_text, Toast.LENGTH_SHORT).show();
                return;
            }
            doTranslate(source);
        });

        // 只保留连接状态显示：本页不再订阅眼镜音频
        BleManager.getInstance(this).setListener(new BleManager.Listener() {
            @Override
            public void onScanFound(BluetoothDevice device, int rssi) {
            }

            @Override
            public void onScanFinished() {
            }

            @Override
            public void onConnected(String deviceName) {
                updateBleState(true);
            }

            @Override
            public void onDisconnected() {
                updateBleState(false);
            }

            @Override
            public void onDeviceInfo(String info) {
            }

            @Override
            public void onFrame(int frameType, byte[] payload) {
            }

            @Override
            public void onLog(String message) {
            }

            @Override
            public void onError(String message) {
            }
        });

        updateBleState(BleManager.getInstance(this).isConnected());
        BleManager.getInstance(this).switchScreen(R1Protocol.SCREEN_TRANSLATE);

        tvResult.setVisibility(View.VISIBLE);
        tvResult.setText("说一句「翻译 今天天气怎么样」\n说完自动翻译并显示到眼镜");

        startPhoneListen();

        if (BuildConfig.DEBUG) {
            debugTextReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    String text = intent.getStringExtra("text");
                    if (text != null && !text.trim().isEmpty()) {
                        autoTranslate(text.trim());
                    }
                }
            };
            androidx.core.content.ContextCompat.registerReceiver(this, debugTextReceiver,
                    new android.content.IntentFilter("com.app.glassesApp.DEBUG_TRANSLATE"),
                    androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
        }
    }

    // ===================== 手机麦克风听写 =====================

    private void startPhoneListen() {
        restoreVoiceCommand = PhoneVoiceCommand.isRunning();
        if (restoreVoiceCommand) PhoneVoiceCommand.stop();   // 让出麦克风

        if (!PhoneSpeechSource.isAvailable(this)) {
            tvBleState.setText("本机没有系统语音识别服务，无法语音输入");
            tvResult.setText("本机未提供语音识别服务：\n请直接在输入框输入内容后点「翻译」，\n或改用眼镜端语音。");
            return;
        }
        tvBleState.setText("正在听 · 说「翻译 今天天气怎么样」");
        PhoneSpeechSource.start(this, this::onHeardText);
    }

    private void onHeardText(String raw) {
        String flat = raw.replaceAll("[\\s，,。.!！?？、：:；;]", "");
        if (flat.isEmpty() || flat.length() > 40) return;

        String content = stripTrigger(flat);
        if (content == null) return;   // 没说"翻译"，当普通说话放过

        long now = System.currentTimeMillis();
        if (content.equals(lastText) && now - lastTextAt < 3000) return;
        lastText = content;
        lastTextAt = now;

        autoTranslate(content);
    }

    /**
     * 从「翻译 今天天气怎么样」「今天天气怎么样 翻译成英文」里取出真正要翻的内容。
     * 没命中触发词返回 null。
     */
    static String stripTrigger(String t) {
        for (String tr : TRIGGERS) {
            int i = t.indexOf(tr);
            if (i < 0) continue;
            String before = t.substring(0, i);
            String after = t.substring(i + tr.length());
            // 取更长的一侧："翻译xxx" 取 after；"xxx翻译成英文" 取 before
            String content = after.length() >= before.length() ? after : before;
            content = content.replaceAll("^(一下|这句|这句话|下面这句|一句)", "");
            content = content.replaceAll("(用英语|用英文|成英文|成英语|的英文|的英语|怎么说)$", "");
            if (content.length() >= 2) return content;
        }
        return null;
    }

    // ===================== 翻译 =====================

    /** 手动点按钮：按当前语言方向翻 */
    private void doTranslate(String source) {
        String from = zhToEn ? "zh" : "en";
        String to = zhToEn ? "en" : "zh";
        tvResult.setVisibility(View.VISIBLE);
        tvResult.setText("翻译中…");
        BaiduTranslateApi.translate(source, from, to, new BaiduTranslateApi.TranslateCallback() {
            @Override
            public void onSuccess(String translatedText) {
                boolean ok = pushToGlasses(source, translatedText);
                tvResult.setText(translatedText + (ok ? "\n已回传眼镜 (0x15)" : "\n眼镜未连接，仅本机显示"));
            }

            @Override
            public void onError(String errorMsg) {
                tvResult.setText("翻译失败：" + errorMsg);
            }
        });
    }

    /** 语音说的一句：自动判方向 → 翻译 → 回传眼镜 */
    private void autoTranslate(String text) {
        boolean isZh = HAS_ZH.matcher(text).find();
        zhToEn = isZh;
        refreshLangLabel();
        etSourceText.setText(text);

        String from = isZh ? "zh" : "en";
        String to = isZh ? "en" : "zh";
        tvResult.setVisibility(View.VISIBLE);
        tvResult.setText("「" + text + "」\n翻译中…");

        BaiduTranslateApi.translate(text, from, to, new BaiduTranslateApi.TranslateCallback() {
            @Override
            public void onSuccess(String translatedText) {
                boolean ok = pushToGlasses(text, translatedText);
                tvResult.setText(text + "\n" + translatedText
                        + (ok ? "\n已回传眼镜 (0x15)" : "\n眼镜未连接，仅本机显示"));
            }

            @Override
            public void onError(String errorMsg) {
                tvResult.setText(text + "\n翻译失败：" + errorMsg
                        + "\n（百度免费版 1 次/秒，稍等再说一句）");
            }
        });
    }

    /** 按协议 0x15 把原文+译文写到眼镜翻译屏 */
    private boolean pushToGlasses(String src, String dst) {
        BleManager ble = BleManager.getInstance(this);
        if (!ble.isConnected()) return false;
        return ble.sendTranslateText(src, dst);
    }

    private void updateBleState(boolean connected) {
        if (tvBleState == null) return;
        // 状态行优先显示"正在听"，眼镜连接状态挂在后面
        if (PhoneSpeechSource.isRunning()) {
            tvBleState.setText("正在听 · 说「翻译 今天天气怎么样」"
                    + (connected ? "" : " · 眼镜未连接"));
        } else {
            tvBleState.setText(connected ? "眼镜已连接" : "眼镜未连接");
        }
        tvBleState.setTextColor(connected ? 0xFF2E7D32 : 0xFF999999);
    }

    private void refreshLangLabel() {
        if (zhToEn) {
            tvSourceLang.setText(R.string.lang_zh);
            tvTargetLang.setText(R.string.lang_en);
        } else {
            tvSourceLang.setText(R.string.lang_en);
            tvTargetLang.setText(R.string.lang_zh);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (debugTextReceiver != null) {
            unregisterReceiver(debugTextReceiver);
            debugTextReceiver = null;
        }
        PhoneSpeechSource.stop();
        // 把主界面的"手机语音控制"还回去，用户离开后还能说"打开导航"
        if (restoreVoiceCommand && !PhoneVoiceCommand.isRunning()) {
            PhoneVoiceCommand.start(this);
        }
        BleManager.getInstance(this).setListener(null);
    }
}
