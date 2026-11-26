package utils;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 眼镜麦克风 → 手机端识别的桥接
 *
 * 眼镜只说"翻译一下你好"这类话时，0x01 语音指令里只有指令 ID，没有文本。
 * 协议里唯一能拿到说话的通道是 0x40 音频流：8kHz / 8bit 有符号 PCM，20ms 一帧。
 * 所以这里把音频累计、转 16kHz/16bit、按 2 秒切块送去现有流式识别，
 * 识别出稳定句子后交给页面去翻译并回传 0x15。
 */
public final class GlassesAudioBridge {

    private static final String TAG = "GlassesAudioBridge";

    /** 每块上传的时长：2 秒（16k/16bit 单声道 = 64000 字节） */
    private static final int CHUNK_BYTES = 16000 * 2 * 2;
    /** 上传后若这块没有任何新词，认为一句话说完了 */
    private static final boolean FLUSH_ON_EMPTY_CHUNK = true;

    public interface Listener {
        /** 实时识别进度（可能还在变） */
        void onPartial(String text);

        /** 一句话说完了，交给页面翻译 */
        void onSentence(String text);

        void onError(String message);
    }

    private final BleManager ble;
    private final Listener listener;
    private final Context appContext;
    /** 调试用：把前几块音频落盘，用来确认眼镜麦克风到底采到了什么 */
    private int dbgSaved;

    private final ByteArrayOutputStream acc = new ByteArrayOutputStream();
    private final StringBuilder pending = new StringBuilder();

    private boolean running;
    private short lastSample;
    private String sessionId;

    private long lastFrameAt;
    private final android.os.Handler handler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    // 帧统计，用来确认音频流是否真的在推
    private int frameCount;
    private int lastSeq = -1;
    private int dropCount;
    private int errorCount;
    private long startAt;

    public GlassesAudioBridge(Context context, Listener listener) {
        this.ble = BleManager.getInstance(context);
        this.listener = listener;
        this.appContext = context.getApplicationContext();
    }

    public boolean start() {
        if (running) return true;
        Log.d(TAG, "start: connected=" + ble.isConnected());
        if (!ble.isConnected()) {
            listener.onError("眼镜未连接");
            return false;
        }
        sessionId = "glasses-" + System.currentTimeMillis();
        acc.reset();
        pending.setLength(0);
        lastSample = 0;
        frameCount = 0;
        lastSeq = -1;
        dropCount = 0;
        errorCount = 0;
        startAt = System.currentTimeMillis();
        dbgSaved = 0;
        running = true;

        ble.setAudioFrameListener(this::onAudioFrame);
        boolean ok = ble.subscribeAudio(true);
        Log.d(TAG, "subscribeAudio ok=" + ok);
        if (!ok) {
            running = false;
            listener.onError("音频订阅失败");
        } else {
            lastFrameAt = System.currentTimeMillis();
            scheduleIdleCheck();
        }
        return ok;
    }

    /**
     * 固件如果做了 VAD，安静时可能不发帧；说完话帧一停，最后不满一块的音频就永远上不去。
     * 这里每 600ms 看一次：超过 1.2s 没有新帧且缓冲区有数据，就把尾巴补传一次。
     */
    private void scheduleIdleCheck() {
        handler.postDelayed(() -> {
            if (!running) return;
            long idleMs = System.currentTimeMillis() - lastFrameAt;
            int size;
            synchronized (acc) {
                size = acc.size();
            }
            if (idleMs > 1200 && size > 0) {
                Log.d(TAG, "音频静默 " + idleMs + "ms，补传尾巴 " + size + "B");
                upload(false);
            }
            scheduleIdleCheck();
        }, 600);
    }

    public void stop() {
        if (!running) return;
        running = false;
        ble.setAudioFrameListener(null);
        ble.subscribeAudio(false);
        Log.d(TAG, "音频流结束：共 " + frameCount + " 帧，丢 " + dropCount
                + " 帧，时长约 " + (System.currentTimeMillis() - startAt) / 1000 + "s");
        // 把尾巴也识别掉
        if (acc.size() > 0) {
            upload(true);
        }
    }

    public int getFrameCount() { return frameCount; }

    public boolean isRunning() { return running; }

    // ===================== 音频处理 =====================

    private void onAudioFrame(int seq, byte[] pcm8k) {
        if (!running || pcm8k == null || pcm8k.length == 0) return;
        frameCount++;
        lastFrameAt = System.currentTimeMillis();

        // 协议 8.1：seq 循环 0-65535，可用于丢帧检测
        for (byte b : pcm8k) {
            int u = b & 0xFF;
            if (u < blkMin) blkMin = u;
            if (u > blkMax) blkMax = u;
        }
        if (lastSeq >= 0) {
            int expect = (lastSeq + 1) & 0xFFFF;
            if (seq != expect) {
                dropCount++;
            }
        }
        lastSeq = seq;

        if (frameCount == 1) {
            Log.d(TAG, "收到首个音频帧 seq=" + seq + " 长度=" + pcm8k.length
                    + " hex=" + R1Protocol.toHexString(pcm8k));
        } else if (frameCount == 2 || frameCount == 3) {
            Log.d(TAG, "音频帧 seq=" + seq + " hex=" + R1Protocol.toHexString(pcm8k));
        } else if (frameCount % 100 == 0) {
            Log.d(TAG, "音频帧统计: " + frameCount + " 帧, seq=" + seq + ", 丢 " + dropCount);
        }

        byte[] pcm16k = to16k16bit(pcm8k);
        synchronized (acc) {
            acc.write(pcm16k, 0, pcm16k.length);
        }

        int size;
        synchronized (acc) {
            size = acc.size();
        }
        if (size >= CHUNK_BYTES) {
            upload(false);
        }
    }

    /** 直流偏置估计：固件到底是 8bit 有符号（静音 0x00）还是无符号（静音 0x80）不确定，去直流后两种都能用 */
    private double dcOffset = -1;
    /** 补偿 8bit 麦克风电平偏低，让 ASR 的 VAD 能判出有人声 */
    private static final double GAIN = 256.0;
    /** 当前块内 8bit 原始值的范围，用来看麦克风到底有没有采到声音 */
    private int blkMin = 255;
    private int blkMax = 0;

    /**
     * 8kHz / 8bit → 16kHz / 16bit，小端
     * 先减掉直流（否则静音 0x80 会被当成负满幅，整段变成直流噪声，ASR 直接判 empty speech），
     * 再放大、在相邻样本间插值补出 16k。
     */
    private byte[] to16k16bit(byte[] in8k) {
        int n = in8k.length;
        if (dcOffset < 0) {
            double sum = 0;
            for (byte b : in8k) sum += (b & 0xFF);
            dcOffset = sum / n;
        }
        for (byte b : in8k) dcOffset += 0.01 * (((b & 0xFF)) - dcOffset);

        byte[] out = new byte[n * 4];
        for (int i = 0; i < n; i++) {
            int v = (int) (((in8k[i] & 0xFF) - dcOffset) * GAIN);
            if (v > 32000) v = 32000;
            else if (v < -32000) v = -32000;
            short cur = (short) v;
            short mid = (short) ((lastSample + cur) / 2);
            int o = i * 4;
            out[o] = (byte) (cur & 0xFF);           // 偶数位：原样本
            out[o + 1] = (byte) ((cur >> 8) & 0xFF);
            out[o + 2] = (byte) (mid & 0xFF);       // 奇数位：插值
            out[o + 3] = (byte) ((mid >> 8) & 0xFF);
            lastSample = cur;
        }
        return out;
    }

    private void upload(boolean isFinal) {
        byte[] pcm;
        synchronized (acc) {
            pcm = acc.toByteArray();
            acc.reset();
        }
        if (pcm.length == 0 && !isFinal) return;

        int peak = 0;
        long sq = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            short v = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            int a = Math.abs(v);
            if (a > peak) peak = a;
            sq += (long) v * v;
        }
        int rms = pcm.length > 1 ? (int) Math.sqrt((double) sq / (pcm.length / 2)) : 0;
        Log.d(TAG, "上传 " + String.format("%.1f", pcm.length / 32000.0) + "s dc="
                + (int) dcOffset + " 原始范围=" + blkMin + "~" + blkMax
                + " peak=" + peak + " rms=" + rms + " final=" + isFinal);
        blkMin = 255;
        blkMax = 0;

        // 50Hz 工频陷波 + 200Hz 高通：眼镜插着充电线时麦克风会被电源纹波打满，
        // 不去掉这层，识别出来的全是"二零一零"这类噪声
        pcm = filterMainsHum(pcm);

        int peak2 = 0;
        long sq2 = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            short v = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            int a = Math.abs(v);
            if (a > peak2) peak2 = a;
            sq2 += (long) v * v;
        }
        int rms2 = pcm.length > 1 ? (int) Math.sqrt((double) sq2 / (pcm.length / 2)) : 0;

        // 语音电平偏低时按块自适配增益，目标 rms 4000（最多 8 倍，别把噪声也放大）
        if (rms2 > 0 && rms2 < 4000) {
            double g = Math.min(4000.0 / rms2, 8.0);
            for (int i = 0; i + 1 < pcm.length; i += 2) {
                int v = (int) (((short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8))) * g);
                if (v > 32000) v = 32000;
                else if (v < -32000) v = -32000;
                pcm[i] = (byte) (v & 0xFF);
                pcm[i + 1] = (byte) ((v >> 8) & 0xFF);
            }
            Log.d(TAG, "自适配增益 ×" + String.format("%.2f", g));
        }
        Log.d(TAG, "处理后 peak=" + peak2 + " rms=" + rms2);

        byte[] wav = pcmToWav(pcm, 16000, 16, 1);
        saveDebugChunk(wav);
        DiarizeApi.streamDiarize(wav, sessionId, isFinal, new DiarizeApi.StreamCallback() {
            @Override
            public void onChunk(List<DiarizeApi.StreamSegment> segments, boolean finalChunk) {
                if (!running && !finalChunk) return;
                boolean hasText = false;
                if (segments != null) {
                    for (DiarizeApi.StreamSegment s : segments) {
                        if (s == null || s.text == null) continue;
                        String t = s.text.trim();
                        if (t.isEmpty()) continue;
                        pending.append(t);
                        hasText = true;
                    }
                }
                if (hasText) {
                    listener.onPartial(pending.toString());
                } else if (FLUSH_ON_EMPTY_CHUNK) {
                    flushSentence();
                }
                if (finalChunk) {
                    flushSentence();
                }
            }

            @Override
            public void onError(String errorMsg) {
                if (!running) return;
                errorCount++;
                // 服务不可达时每 2 秒都会失败一次，连续两次就停下，别刷屏
                if (errorCount >= 2) {
                    listener.onError("识别服务不可用：" + errorMsg);
                    synchronized (acc) {
                        acc.reset();
                    }
                    stop();
                }
            }
        });
    }

    /** 50Hz 陷波器 + 200Hz 高通的状态 */
    private double nbX1, nbX2, nbY1, nbY2;
    private double hpInPrev, hpOutPrev;
    private static final double HP_A = 0.92;

    /**
     * 眼镜麦克风在充电时会拾到电源 50Hz 纹波，幅度比人声大得多，直接送识别只会得到噪声。
     * 这里先做二阶 50Hz 陷波，再做一阶 200Hz 高通，把人声频段以上的能量保留下来。
     */
    private byte[] filterMainsHum(byte[] pcm) {
        byte[] out = new byte[pcm.length];
        double w0 = 2 * Math.PI * 50 / 16000.0;
        double cw = Math.cos(w0);
        double r = 0.97;
        double b1 = -2 * cw;
        double a1 = -2 * r * cw;
        double a2 = r * r;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            double x = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            double y = x + b1 * nbX1 + nbX2 - a1 * nbY1 - a2 * nbY2;
            nbX2 = nbX1;
            nbX1 = x;
            nbY2 = nbY1;
            nbY1 = y;
            double hp = HP_A * (hpOutPrev + y - hpInPrev);
            hpInPrev = y;
            hpOutPrev = hp;
            int v = (int) hp;
            if (v > 32000) v = 32000;
            else if (v < -32000) v = -32000;
            out[i] = (byte) (v & 0xFF);
            out[i + 1] = (byte) ((v >> 8) & 0xFF);
        }
        return out;
    }

    /** 调试：把前 3 块音频写到 App 私有目录，供 adb 拉回确认麦克风采到的到底是什么 */
    private void saveDebugChunk(byte[] wav) {
        if (dbgSaved >= 3) return;
        try {
            java.io.File dir = appContext.getExternalFilesDir(null);
            if (dir == null) dir = appContext.getFilesDir();
            java.io.File f = new java.io.File(dir, "dbg" + dbgSaved + ".wav");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
            fos.write(wav);
            fos.close();
            Log.d(TAG, "已保存 " + f.getAbsolutePath() + " " + wav.length + "B");
        } catch (Exception e) {
            Log.w(TAG, "音频落盘失败: " + e);
        }
        dbgSaved++;
    }

    /** 全是数字汉字的"文本"基本都是麦克风底噪被硬识别出来的，不要回传眼镜 */
    private static final Pattern NOISE_ONLY = Pattern.compile(
            "[零〇一二三四五六七八九十百千万亿点\\s.]+");

    /** 把累积的一句话处理掉：去掉"翻译一下"这类前缀后交给页面 */
    private void flushSentence() {
        String raw = pending.toString().trim();
        pending.setLength(0);
        String text = stripCommand(raw);
        if (text.isEmpty()) return;
        if (NOISE_ONLY.matcher(text).matches()) {
            Log.d(TAG, "丢弃噪声文本: " + text);
            return;
        }
        Log.d(TAG, "成句: " + text);
        listener.onSentence(text);
    }

    private static final Pattern CMD_PREFIX = Pattern.compile(
            "^(请|麻烦)?(帮我|给我|帮忙)?(翻译一下|翻译成中文|翻译成英文|翻译|翻成中文|翻成英文|用英语怎么说|英文怎么说|中文怎么说)[,，:：\\s]*");

    static String stripCommand(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        t = CMD_PREFIX.matcher(t).replaceFirst("");
        t = t.replaceAll("^[\\s,，。.!！?？:：]+", "").replaceAll("[\\s,，。.!！?？:：]+$", "");
        return t.trim();
    }

    /** PCM → WAV（44 字节标准头，小端） */
    private static byte[] pcmToWav(byte[] pcm, int sampleRate, int bitsPerSample, int channels) {
        int dataLen = pcm.length;
        int byteRate = sampleRate * channels * bitsPerSample / 8;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put(new byte[]{'R', 'I', 'F', 'F'});
        header.putInt(36 + dataLen);
        header.put(new byte[]{'W', 'A', 'V', 'E'});
        header.put(new byte[]{'f', 'm', 't', ' '});
        header.putInt(16);
        header.putShort((short) 1);                        // PCM
        header.putShort((short) channels);
        header.putInt(sampleRate);
        header.putInt(byteRate);
        header.putShort((short) (channels * bitsPerSample / 8));
        header.putShort((short) bitsPerSample);
        header.put(new byte[]{'d', 'a', 't', 'a'});
        header.putInt(dataLen);

        byte[] out = new byte[44 + dataLen];
        System.arraycopy(header.array(), 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, dataLen);
        return out;
    }
}
