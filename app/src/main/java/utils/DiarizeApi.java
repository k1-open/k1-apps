package utils;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地 FunASR 说话人分离服务 API
 *
 * 对应电脑端 server/main.py 的 FastAPI 服务。
 * 使用前请先在电脑上启动服务，并确认手机和电脑在同一局域网。
 */
public class DiarizeApi {

    private static final String TAG = "DiarizeApi";

    // ============ 配置 ============
    // 默认走 USB 调试反打端口，手机用 127.0.0.1:8000 访问电脑上的 server/main.py：
    //   adb reverse tcp:8000 tcp:8000
    // 同一局域网时改为电脑的局域网 IP（如 http://192.168.1.10:8000），
    // 在"语音转录"页面点顶部地址即可修改，改完存 SharedPreferences，不再需要改代码。
    public static final String DEFAULT_BASE = "http://127.0.0.1:8000";

    private static final String PREFS = "diarize_cfg";
    private static final String KEY_BASE = "server_base";
    private static volatile String serverBase = DEFAULT_BASE;

    /** App 启动时调用一次，读回用户上次配置的地址 */
    public static void init(android.content.Context context) {
        String saved = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                .getString(KEY_BASE, DEFAULT_BASE);
        serverBase = normalize(saved);
    }

    public static String getServerBase() {
        return serverBase;
    }

    /** 保存并立即生效 */
    public static void setServerBase(android.content.Context context, String base) {
        String v = normalize(base);
        serverBase = v;
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString(KEY_BASE, v).apply();
    }

    private static String normalize(String base) {
        if (base == null) return DEFAULT_BASE;
        String v = base.trim();
        if (v.isEmpty()) return DEFAULT_BASE;
        if (!v.startsWith("http://") && !v.startsWith("https://")) v = "http://" + v;
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }
    // ==============================

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    /** 说话人分段结果 */
    public static class Segment {
        public double start;
        public double end;
        public String speaker;
        public String text;
    }

    /** 说话人汇总转写 */
    public static class SpeakerText {
        public String speaker;
        public String text;
    }

    /** 完整结果回调 */
    public interface DiarizeCallback {
        void onSuccess(double duration, int numSpeakers, java.util.List<Segment> segments, java.util.List<SpeakerText> speakerTexts);
        void onError(String errorMsg);
    }

    /** 流式分段结果（单块） */
    public static class StreamSegment {
        public String speaker;
        public String text;
        public double start;
        public double end;
    }

    /** 流式回调：每上传一个切片返回一次识别结果 */
    public interface StreamCallback {
        void onChunk(java.util.List<StreamSegment> segments, boolean isFinal);
        void onError(String errorMsg);
    }

    /**
     * 上传音频文件进行说话人分离
     *
     * @param wavBytes    WAV 音频字节数据
     * @param numSpeakers 预期说话人数（可选，传 null 自动检测）
     * @param callback    结果回调
     */
    public static void diarize(byte[] wavBytes, Integer numSpeakers, DiarizeCallback callback) {
        EXECUTOR.execute(() -> {
            try {
                String result = requestDiarize(wavBytes, numSpeakers);
                parseAndCallback(result, callback);
            } catch (Exception e) {
                Log.e(TAG, "diarize error", e);
                postOnError(callback, e.getMessage());
            }
        });
    }

    /** 子线程：发起 HTTP POST 请求 */
    private static String requestDiarize(byte[] wavBytes, Integer numSpeakers) throws Exception {
        String urlStr = getServerBase() + "/diarize";
        if (numSpeakers != null) {
            urlStr += "?num_speakers=" + numSpeakers;
        }

        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(120000);  // 说话人分离可能较慢，给 2 分钟
        conn.setDoOutput(true);

        // multipart boundary（Content-Type 和请求体里必须一致）
        String boundary = "===DiaryBoundary7MA4YWxkTrZu0gW===";
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        // 手动构造 multipart/form-data 请求体
        ByteArrayOutputStream baos = new ByteArrayOutputStream();

        // 文件部分
        baos.write(("--" + boundary + "\r\n").getBytes("UTF-8"));
        baos.write(("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n").getBytes("UTF-8"));
        baos.write("Content-Type: audio/wav\r\n\r\n".getBytes("UTF-8"));
        baos.write(wavBytes);
        baos.write("\r\n".getBytes("UTF-8"));

        // 结束边界
        baos.write(("--" + boundary + "--\r\n").getBytes("UTF-8"));

        byte[] body = baos.toByteArray();
        conn.setRequestProperty("Content-Length", String.valueOf(body.length));

        OutputStream os = conn.getOutputStream();
        os.write(body);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        reader.close();
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + sb);
        }
        return sb.toString();
    }

    /** 解析 JSON 结果并回调 */
    private static void parseAndCallback(String json, DiarizeCallback callback) throws Exception {
        JSONObject obj = new JSONObject(json);
        boolean success = obj.optBoolean("success", false);
        if (!success) {
            String err = obj.optString("error", "未知错误");
            postOnError(callback, err);
            return;
        }

        double duration = obj.optDouble("duration", 0);
        int numSpeakers = obj.optInt("num_speakers", 0);
        JSONArray arr = obj.getJSONArray("segments");

        java.util.List<Segment> list = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject seg = arr.getJSONObject(i);
            Segment s = new Segment();
            s.start = seg.getDouble("start");
            s.end = seg.getDouble("end");
            s.speaker = seg.getString("speaker");
            s.text = seg.optString("text", "");
            list.add(s);
        }

        // 说话人汇总转写
        java.util.List<SpeakerText> textList = new java.util.ArrayList<>();
        JSONArray textArr = obj.optJSONArray("speaker_texts");
        if (textArr != null) {
            for (int i = 0; i < textArr.length(); i++) {
                JSONObject st = textArr.getJSONObject(i);
                SpeakerText sp = new SpeakerText();
                sp.speaker = st.getString("speaker");
                sp.text = st.optString("text", "");
                textList.add(sp);
            }
        }

        MAIN_HANDLER.post(() -> {
            if (callback != null) callback.onSuccess(duration, numSpeakers, list, textList);
        });
    }

    private static void postOnError(DiarizeCallback cb, String msg) {
        MAIN_HANDLER.post(() -> {
            if (cb != null) cb.onError(msg);
        });
    }

    /**
     * 上传一个音频切片进行流式识别（录音过程中每 ~2.5s 调用一次）
     *
     * @param wavBytes 本切片的 WAV 音频字节
     * @param sessionId 本次录音的会话 ID（同一段录音全程保持一致）
     * @param isFinal   是否为最后一块（录音停止时的最后一次调用传 true）
     * @param callback  结果回调（主线程）
     */
    public static void streamDiarize(byte[] wavBytes, String sessionId, boolean isFinal, StreamCallback callback) {
        EXECUTOR.execute(() -> {
            try {
                String result = requestStream(wavBytes, sessionId, isFinal);
                parseStreamResult(result, isFinal, callback);
            } catch (Exception e) {
                Log.e(TAG, "stream error", e);
                postStreamError(callback, e.getMessage());
            }
        });
    }

    /** 子线程：发起流式 HTTP POST 请求 */
    private static String requestStream(byte[] wavBytes, String sessionId, boolean isFinal) throws Exception {
        String urlStr = getServerBase() + "/stream?session_id=" + sessionId + "&is_final=" + isFinal;

        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(60000);  // 流式单块处理较快，给 1 分钟
        conn.setDoOutput(true);

        String boundary = "===DiaryBoundary7MA4YWxkTrZu0gW===";
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        baos.write(("--" + boundary + "\r\n").getBytes("UTF-8"));
        baos.write(("Content-Disposition: form-data; name=\"file\"; filename=\"chunk.wav\"\r\n").getBytes("UTF-8"));
        baos.write("Content-Type: audio/wav\r\n\r\n".getBytes("UTF-8"));
        baos.write(wavBytes);
        baos.write("\r\n".getBytes("UTF-8"));
        baos.write(("--" + boundary + "--\r\n").getBytes("UTF-8"));

        byte[] body = baos.toByteArray();
        conn.setRequestProperty("Content-Length", String.valueOf(body.length));

        OutputStream os = conn.getOutputStream();
        os.write(body);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        reader.close();
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + sb);
        }
        return sb.toString();
    }

    /** 解析流式 JSON 结果并回调 */
    private static void parseStreamResult(String json, boolean isFinal, StreamCallback callback) throws Exception {
        JSONObject obj = new JSONObject(json);
        boolean success = obj.optBoolean("success", false);
        if (!success) {
            String err = obj.optString("error", "未知错误");
            postStreamError(callback, err);
            return;
        }

        JSONArray arr = obj.optJSONArray("segments");
        java.util.List<StreamSegment> list = new java.util.ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject seg = arr.getJSONObject(i);
                StreamSegment s = new StreamSegment();
                s.speaker = seg.getString("speaker");
                s.text = seg.optString("text", "");
                s.start = seg.optDouble("start", 0);
                s.end = seg.optDouble("end", 0);
                list.add(s);
            }
        }

        MAIN_HANDLER.post(() -> {
            if (callback != null) callback.onChunk(list, isFinal);
        });
    }

    private static void postStreamError(StreamCallback cb, String msg) {
        MAIN_HANDLER.post(() -> {
            if (cb != null) cb.onError(msg);
        });
    }
}
