package utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 百度翻译开放平台 - 通用文本翻译 API
 * 文档：https://api.fanyi.baidu.com/doc/21

 * 接口：GET https://fanyi-api.baidu.com/api/trans/vip/translate
 * 参数：q(待翻译文本) from(源语言) to(目标语言) appid salt(随机数) sign(签名)
 * 签名：sign = MD5(appid + q + salt + 密钥)，32位小写；q 不参与 URL 编码

 * 使用前请到百度翻译开放平台（https://fanyi-api.baidu.com）注册应用，
 * 将下方 APP_ID / SECRET_KEY 替换为你的真实密钥。
 */
public class BaiduTranslateApi {

    private static final String TAG = "BaiduTranslate";

    // 从构建配置注入（根目录 secrets.properties → BuildConfig），代码里不留明文
    private static final String APP_ID = com.app.glassesApp.BuildConfig.BAIDU_APPID;
    private static final String SECRET_KEY = com.app.glassesApp.BuildConfig.BAIDU_SECRET;
    /** 是否配置了百度翻译密钥 */
    public static boolean isConfigured() {
        return !APP_ID.trim().isEmpty() && !SECRET_KEY.trim().isEmpty();
    }
    // ====================================================================

    private static final String API_URL = "https://fanyi-api.baidu.com/api/trans/vip/translate";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    /**
     * 翻译结果回调
     */
    public interface TranslateCallback {
        void onSuccess(String translatedText);
        void onError(String errorMsg);
    }

    /**
     * 异步翻译，自动切回主线程回调
     *
     * @param q    待翻译文本
     * @param from 源语言代码，如 zh（可传 auto 自动检测）
     * @param to   目标语言代码，如 en
     */
    public static void translate(final String q, final String from, final String to, final TranslateCallback callback) {
        EXECUTOR.execute(() -> {
            if (!isConfigured()) {
                postOnError(callback, "未配置百度翻译 APP_ID / SECRET_KEY（见 secrets.properties.example）");
                return;
            }
            if (q == null || q.trim().isEmpty()) {
                postOnError(callback, "没有可翻译的内容");
                return;
            }
            final String key = from + "|" + to + "|" + q;
            synchronized (CACHE) {
                String hit = CACHE.get(key);
                if (hit != null) {
                    Log.d(TAG, "命中缓存: " + q);
                    postOnSuccess(callback, hit);
                    return;
                }
            }
            try {
                String text = requestWithRetry(q, from, to);
                synchronized (CACHE) {
                    CACHE.put(key, text);
                }
                postOnSuccess(callback, text);
            } catch (Exception e) {
                Log.e(TAG, "translate error", e);
                postOnError(callback, e.getMessage());
            }
        });
    }

    /** 免费版 QPS 限制在 1 次/秒，客户端自己排队，避免踩 54003 */
    private static final Object THROTTLE = new Object();
    private static long lastRequestAt;

    private static final java.util.LinkedHashMap<String, String> CACHE =
            new java.util.LinkedHashMap<String, String>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, String> eldest) {
                    return size() > 50;
                }
            };

    private static String requestWithRetry(String q, String from, String to) throws Exception {
        JSONObject obj = new JSONObject(requestThrottled(q, from, to));
        if (!obj.has("error_code")) return parseTrans(obj);

        String code = obj.optString("error_code");
        String msg = obj.optString("error_msg", "");
        if ("54003".equals(code)) {
            // 频率受限：退避后重试一次
            Thread.sleep(1600);
            obj = new JSONObject(requestThrottled(q, from, to));
            if (!obj.has("error_code")) return parseTrans(obj);
            code = obj.optString("error_code");
            msg = obj.optString("error_msg", "");
        }
        throw new Exception("[" + code + "] " + msg);
    }

    private static String requestThrottled(String q, String from, String to) throws Exception {
        synchronized (THROTTLE) {
            long wait = 1300 - (System.currentTimeMillis() - lastRequestAt);
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ignored) {
                }
            }
            lastRequestAt = System.currentTimeMillis();
            return requestTranslate(q, from, to);
        }
    }

    private static String parseTrans(JSONObject obj) throws Exception {
        JSONArray arr = obj.getJSONArray("trans_result");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(arr.getJSONObject(i).getString("dst"));
        }
        return sb.toString();
    }

    /**
     * 发起 HTTP 请求并获取响应（子线程调用）
     */
    private static String requestTranslate(String q, String from, String to) throws Exception {
        // 随机数
        String salt = String.valueOf(new Random().nextInt(100000) + 10000);

        // 签名：MD5(appid + q + salt + 密钥)，q 为原始文本不编码
        String signSrc = APP_ID + q + salt + SECRET_KEY;
        String sign = md5(signSrc);

        // 请求参数（q 需 URL 编码）
        String params = "q=" + URLEncoder.encode(q, "UTF-8")
                + "&from=" + from
                + "&to=" + to
                + "&appid=" + APP_ID
                + "&salt=" + salt
                + "&sign=" + sign;

        URL url = new URL(API_URL + "?" + params);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("Accept", "application/json");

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
        return sb.toString();
    }

    /**
     * MD5 加密，返回 32 位小写
     */
    private static String md5(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] bytes = digest.digest(input.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            String hex = Integer.toHexString(b & 0xFF);
            if (hex.length() == 1) sb.append('0');
            sb.append(hex);
        }
        return sb.toString();
    }

    private static void postOnSuccess(TranslateCallback cb, String text) {
        if (cb == null) return;
        MAIN_HANDLER.post(() -> cb.onSuccess(text));
    }

    private static void postOnError(TranslateCallback cb, String msg) {
        if (cb == null) return;
        MAIN_HANDLER.post(() -> cb.onError(msg));
    }
}
