package com.app.glassesApp;

import android.Manifest;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import utils.DiarizeApi;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * 语音转录 + 说话人分离页面（手机麦克风录音，流式实时转写）
 *
 * 流程:
 * 1. 点击开始录音 → AudioRecord 录 PCM，每 ~2.5s 自动切块上传 /stream
 * 2. 服务端逐块返回识别结果，页面实时追加显示 "spk1：内容"
 * 3. 点击停止 → 剩余音频作为最后一块上传（is_final=true）
 */
public class TranscribeActivity extends AppCompatActivity {

    private static final String TAG = "TranscribeActivity";
    private static final int REQUEST_RECORD_AUDIO = 2001;

    // 音频参数：16kHz / 16bit / 单声道（FunASR 标准格式）
    private static final int SAMPLE_RATE = 16000;
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

    // 流式参数：每块时长（秒）
    private static final long STREAM_CHUNK_MS = 1000;
    private static final int MIN_UPLOAD_BYTES = SAMPLE_RATE * 2 * 2;  // 少于 2 秒不上传

    private TextView tvStatus;
    private TextView tvResult;
    private TextView tvServer;
    private ScrollView scrollView;
    private Button btnStartStop;

    private AudioRecord audioRecord;
    private volatile boolean isRecording = false;
    private Thread recordThread;
    private Thread streamThread;

    // 录音线程写入、切片线程取走的 PCM 块队列
    private final Object streamLock = new Object();
    private final List<byte[]> pcmChunks = new ArrayList<>();
    private int pcmChunkBytes = 0;

    // 当前会话 ID（本次录音全程一致）
    private String sessionId;

    // 流式显示状态
    private final StringBuilder displayBuf = new StringBuilder();
    private String lastSpkName = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_transcribe);
        utils.WindowInsetsUtil.applySystemBars(this, R.id.transcribeRoot);

        tvStatus = findViewById(R.id.tvStatus);
        tvResult = findViewById(R.id.tvResult);
        tvServer = findViewById(R.id.tvServer);
        initServerConfig();
        scrollView = findViewById(R.id.scrollView);
        btnStartStop = findViewById(R.id.btnStartStop);
        TextView btnBack = findViewById(R.id.btnBack);

        // 隐藏蓝牙状态行
        TextView tvBleState = findViewById(R.id.tvBleState);
        tvBleState.setVisibility(android.view.View.GONE);

        btnBack.setOnClickListener(v -> finish());

        btnStartStop.setOnClickListener(v -> {
            if (isRecording) {
                stopRecording();
            } else {
                startRecording();
            }
        });

        // 检查录音权限
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_RECORD_AUDIO);
        }

        // 让眼镜同步切到转写屏（协议 6.3：0x12，cmd=0xFF，屏幕 ID=10）
        utils.BleManager.getInstance(this).switchScreen(utils.R1Protocol.SCREEN_TRANSCRIBE);
    }

    /** 转写服务地址：显示 + 点击修改 */
    private void initServerConfig() {
        refreshServerLabel();
        tvServer.setOnClickListener(v -> showServerDialog());
    }

    private void refreshServerLabel() {
        if (tvServer == null) return;
        tvServer.setText("转写服务：" + DiarizeApi.getServerBase() + "（点击修改）");
    }

    private void showServerDialog() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        et.setText(DiarizeApi.getServerBase());
        et.setSelection(et.getText().length());
        new android.app.AlertDialog.Builder(this)
                .setTitle("转写服务地址")
                .setMessage("手机与电脑同一局域网：填电脑 IP，例如 http://192.168.1.10:8000\n"
                        + "USB 调试：填 http://127.0.0.1:8000，并在电脑执行 adb reverse tcp:8000 tcp:8000")
                .setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    DiarizeApi.setServerBase(this, et.getText().toString());
                    refreshServerLabel();
                    Toast.makeText(this, "已保存：" + DiarizeApi.getServerBase(), Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("恢复默认", (d, w) -> {
                    DiarizeApi.setServerBase(this, DiarizeApi.DEFAULT_BASE);
                    refreshServerLabel();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 开始录音（流式转写） */
    private void startRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "需要录音权限", Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            int minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
            final int bufferSize = Math.max(minBufferSize, SAMPLE_RATE * 2);  // 至少 1 秒缓冲

            audioRecord = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    bufferSize
            );

            sessionId = "rec-" + System.currentTimeMillis();
            synchronized (streamLock) {
                pcmChunks.clear();
                pcmChunkBytes = 0;
            }
            displayBuf.setLength(0);
            lastSpkName = null;
            tvResult.setText("");

            audioRecord.startRecording();
            isRecording = true;

            // 录音线程：持续读 PCM 进块队列
            recordThread = new Thread(() -> {
                byte[] buffer = new byte[bufferSize];
                while (isRecording) {
                    int read = audioRecord.read(buffer, 0, buffer.length);
                    if (read > 0) {
                        byte[] chunk = new byte[read];
                        System.arraycopy(buffer, 0, chunk, 0, read);
                        synchronized (streamLock) {
                            pcmChunks.add(chunk);
                            pcmChunkBytes += read;
                        }
                    }
                }
            });
            recordThread.start();

            // 流式上传线程：每 2.5s 把累积的 PCM 切块上传
            streamThread = new Thread(() -> {
                while (isRecording) {
                    try {
                        Thread.sleep(STREAM_CHUNK_MS);
                    } catch (InterruptedException e) { break; }
                    if (!isRecording) break;
                    byte[] slice = takePcmSlice();
                    if (slice != null) {//slice.length >= MIN_UPLOAD_BYTES
                        uploadChunk(slice, false);
                    }
                }
            });
            streamThread.start();

            btnStartStop.setText("停止录音");
            btnStartStop.setBackgroundColor(0xFFD32F2F);
            tvStatus.setText("正在启动录音... ");

        } catch (Exception e) {
            Log.e(TAG, "启动录音失败", e);
            Toast.makeText(this, "启动录音失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /** 从块队列取走所有累积 PCM（线程安全） */
    private byte[] takePcmSlice() {
        synchronized (streamLock) {
            if (pcmChunks.isEmpty()) return null;
            int total = pcmChunkBytes;
            byte[] out = new byte[total];
            int pos = 0;
            for (byte[] c : pcmChunks) {
                System.arraycopy(c, 0, out, pos, c.length);
                pos += c.length;
            }
            pcmChunks.clear();
            pcmChunkBytes = 0;
            return out;
        }
    }

    /** 上传一个切片到 /stream，isFinal=false */
    private void uploadChunk(byte[] pcm, boolean isFinal) {
        byte[] wav = pcmToWav(pcm, SAMPLE_RATE, 16, 1);
        DiarizeApi.streamDiarize(wav, sessionId, isFinal, new DiarizeApi.StreamCallback() {
            @Override
            public void onChunk(List<DiarizeApi.StreamSegment> segments, boolean finalChunk) {
                if (segments != null && !segments.isEmpty()) {
                    appendStreamSegments(segments);
                }
                if (finalChunk) {
                    tvStatus.setText("录音结束，转写完成");
                } else {
                    tvStatus.setText("录音中... 实时转写中");
                }
            }

            @Override
            public void onError(String errorMsg) {
                runOnUiThread(() -> {
                    tvStatus.setText("转写中断");
                    tvResult.append("\n[错误] " + errorMsg
                            + "\n[提示] 当前服务地址 " + DiarizeApi.getServerBase()
                            + "，确认电脑服务已启动、手机与服务在同一网络（点上方地址可修改）\n");
                    scrollToBottom();
                });
            }
        });
    }

    /** 停止录音：剩余音频作为最后一块上传 */
    private void stopRecording() {
        isRecording = false;
        try {
            if (recordThread != null) {
                recordThread.join(1000);
                recordThread = null;
            }
        } catch (InterruptedException e) {}
        try {
            if (streamThread != null) {
                streamThread.join(1000);
                streamThread = null;
            }
        } catch (InterruptedException e) {}

        try {
            if (audioRecord != null) {
                audioRecord.stop();
                audioRecord.release();
                audioRecord = null;
            }
        } catch (Exception e) {}

        btnStartStop.setText("开始录音");
        btnStartStop.setBackgroundColor(0xFF1976D2);
        tvStatus.setText("录音结束，处理最后一段...");

        // 剩余的 PCM 作为最后一块（is_final=true）
        byte[] rest = takePcmSlice();
        if (rest != null && rest.length > 0) {
            uploadChunk(rest, true);
        } else {
            tvStatus.setText("录音结束，转写完成");
        }
    }

    /** 把 PCM 数据包装成 WAV 格式（小端序） */
    private byte[] pcmToWav(byte[] pcmData, int sampleRate, int bitsPerSample, int channels) {
        long totalDataLen = pcmData.length;
        long totalAudioLen = totalDataLen;
        long longSampleRate = sampleRate;
        long byteRate = (long) sampleRate * channels * bitsPerSample / 8;

        ByteBuffer buf = ByteBuffer.allocate(44 + (int) totalDataLen);
        buf.order(ByteOrder.LITTLE_ENDIAN);  // WAV 用小端序

        // RIFF 头
        buf.put("RIFF".getBytes());
        buf.putInt((int) (36 + totalAudioLen));
        buf.put("WAVE".getBytes());

        // fmt 块
        buf.put("fmt ".getBytes());
        buf.putInt(16);  // fmt 块大小
        buf.putShort((short) 1);  // PCM 格式
        buf.putShort((short) channels);  // 声道数
        buf.putInt((int) longSampleRate);  // 采样率
        buf.putInt((int) byteRate);  // 字节率
        buf.putShort((short) (channels * bitsPerSample / 8));  // 块对齐
        buf.putShort((short) bitsPerSample);  // 位深

        // data 块
        buf.put("data".getBytes());
        buf.putInt((int) totalDataLen);
        buf.put(pcmData);

        return buf.array();
    }

    /** 追加流式识别结果到显示区（同说话人合并到一行，不同说话人换行） */
    private void appendStreamSegments(List<DiarizeApi.StreamSegment> segments) {
        runOnUiThread(() -> {
            for (DiarizeApi.StreamSegment seg : segments) {
                String spkName = seg.speaker.replace("SPEAKER_", "spk").replaceAll("spk0+(\\d)", "spk$1");
                String text = seg.text == null ? "" : seg.text.trim();
                if (text.isEmpty()) continue;

                if (lastSpkName != null && lastSpkName.equals(spkName)) {
                    // 同一说话人继续：直接追加文字
                    displayBuf.append(text);
                } else {
                    // 换说话人：换行加前缀
                    if (displayBuf.length() > 0) displayBuf.append("\n");
                    displayBuf.append(spkName).append("：").append(text);
                    lastSpkName = spkName;
                }
            }
            tvResult.setText(displayBuf.toString());
            scrollToBottom();
        });
    }

    private void scrollToBottom() {
        scrollView.post(() -> scrollView.fullScroll(ScrollView.FOCUS_DOWN));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECORD_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "需要录音权限才能使用", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isRecording = false;
        if (audioRecord != null) {
            try {
                audioRecord.release();
            } catch (Exception e) {}
            audioRecord = null;
        }
    }
}
