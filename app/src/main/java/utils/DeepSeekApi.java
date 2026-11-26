package utils;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * DeepSeek 对话补全接口封装
 *
 * POST https://api.deepseek.com/chat/completions
 * Authorization: Bearer <API Key>
 *
 * - 模型：deepseek-v4-flash（服务端实际返回 deepseek-flash，同一个模型）
 * - 思考模式：thinking = {"type": "enabled" | "disabled"}，由界面上的开关决定
 * - 联网搜索：在 tools 里声明 {"type": "deepseek_web_search"}，
 *   搜索与抓取都在服务端完成，客户端不需要执行工具；
 *   是否真的联网由模型根据提问自行判断（tool_choice 不能指定这个工具，指定会 400）
 * - 联网结果：正文 content、引用 annotations（url_citation）、
 *   搜索来源 server_tool_calls[].calls[].sources，这里整理成来源列表给界面展示
 * - 多轮对话：messages 里只回传 role + content。按文档，
 *   搜索结果、之前轮次的思考都不会进入后续轮次的上下文，只保留回答正文，
 *   所以不把 server_tool_calls 塞回历史也不会影响后续对话
 */
public class DeepSeekApi {

    private static final String URL = "https://api.deepseek.com/chat/completions";
    private static final String MODEL = "deepseek-v4-flash";
    /**
     * DeepSeek API Key 从构建配置注入（根目录 secrets.properties → BuildConfig），
     * 代码里不留明文；没配置时调用会直接返回"未配置密钥"提示。
     */
    private static final String API_KEY = com.app.glassesApp.BuildConfig.DEEPSEEK_KEY;
    /** 是否配置了 key */
    public static boolean isConfigured() { return !API_KEY.trim().isEmpty(); }
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");

    /** 联网搜索工具的声明名 */
    private static final String TOOL_WEB_SEARCH = "deepseek_web_search";
    /** 一次回答最多列多少条来源，太多没意义也占屏幕 */
    private static final int MAX_SOURCES = 6;

    private static final String BASE_PROMPT =
            "你是一个运行在智能眼镜配套 App 里的 AI 助手，回答要准确、简洁，"
                    + "适合在手机小屏上阅读；除非用户要求详细展开，否则控制在几句话内。";

    /**
     * 用户所在城市，由界面从定位结果写入。空串表示未知。
     * 不填这一项，模型问天气时会自己猜城市（实测会猜成杭州）。
     */
    private volatile String userCity = "";
    /** 今天的日期文本，避免模型把搜到的旧网页当成今天 */
    private volatile String todayText = "";

    private static DeepSeekApi INSTANCE;

    private final OkHttpClient client;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private DeepSeekApi() {
        client = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(150, TimeUnit.SECONDS)   // 思考 + 多步联网检索可能要等一会儿
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        executor = Executors.newSingleThreadExecutor();
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public static DeepSeekApi getInstance() {
        if (INSTANCE == null) {
            synchronized (DeepSeekApi.class) {
                if (INSTANCE == null) {
                    INSTANCE = new DeepSeekApi();
                }
            }
        }
        return INSTANCE;
    }

    /**
     * 写入本轮对话要用的事实：用户所在城市 + 今天的日期。
     * 联网搜索是服务端执行的，工具声明里没有"位置"参数，
     * 所以只能靠系统提示把城市告诉模型，它才会把城市写进搜索词。
     */
    public void setUserContext(String city, String today) {
        this.userCity = city == null ? "" : city.trim();
        this.todayText = today == null ? "" : today.trim();
    }

    /** 系统提示：人设 + 日期 + 城市，缺城市时要求模型反问而不是自己猜 */
    private String buildSystemPrompt() {
        StringBuilder sb = new StringBuilder(BASE_PROMPT);
        if (!todayText.isEmpty()) {
            sb.append("今天的日期是").append(todayText).append("。");
        }
        if (userCity.isEmpty()) {
            sb.append("你不知道用户当前所在城市，凡是涉及天气、出行、本地服务等问题，"
                    + "必须先问清城市再回答，不要自行假设任何城市。");
        } else {
            sb.append("用户当前所在城市是").append(userCity).append("，"
                    + "涉及天气、出行、本地服务等问题默认按这个城市回答，不要换成别的城市。");
        }
        sb.append("联网搜到的网页不一定是最新的，注意信息本身的发布日期，"
                + "不要把旧预报当成今天的实况；日期对不上时要说明信息来源的时间。");
        return sb.toString();
    }

    /** 一轮问答里的一条上下文 */
    public static class Msg {        public final String role;
        public final String content;

        public Msg(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    /** 一条联网来源，界面上做成可点击的链接 */
    public static class Source {
        public String title;   // 标题
        public String url;     // 链接
        public String site;    // 站点 / 域名
        public String snippet; // 搜索摘要，可为空
    }

    public interface Callback {
        /**
         * @param content   最终回答
         * @param reasoning 思维链，非思考模式或没有思考时为空串
         * @param sources   联网搜索来源，没联网时为空列表（不会为 null）
         */
        void onSuccess(String content, String reasoning, List<Source> sources);

        /** 调用失败，message 是给用户看的一句话 */
        void onError(String message);
    }

    /**
     * 发起一次对话补全
     *
     * @param history   当前会话已有的消息（不含本次提问），按时间正序
     * @param thinking  true 走思考模式，false 关掉思考
     * @param webSearch true 声明联网搜索工具，由模型自行判断是否搜索
     */
    public void chat(List<Msg> history, boolean thinking, boolean webSearch, Callback callback) {
        if (!isConfigured()) {
            mainHandler.post(() -> callback.onError(
                    "未配置 DeepSeek API Key（复制 secrets.properties.example 为 secrets.properties 后填入）"));
            return;
        }
        executor.execute(() -> {
            String content = null;
            String reasoning = null;
            List<Source> sources = new ArrayList<>();
            String error = null;
            try {
                JSONObject body = new JSONObject();
                body.put("model", MODEL);
                body.put("stream", false);
                body.put("max_tokens", 4096);

                JSONArray messages = new JSONArray();
                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                sys.put("content", buildSystemPrompt());
                messages.put(sys);
                if (history != null) {
                    for (Msg m : history) {
                        if (m == null || m.content == null || m.content.trim().isEmpty()) continue;
                        JSONObject one = new JSONObject();
                        one.put("role", m.role);
                        one.put("content", m.content);
                        messages.put(one);
                    }
                }
                body.put("messages", messages);

                JSONObject think = new JSONObject();
                think.put("type", thinking ? "enabled" : "disabled");
                body.put("thinking", think);
                if (thinking) {
                    // 思考强度：日常问答用 high 就够
                    body.put("reasoning_effort", "high");
                } else {
                    // 思考模式下 temperature 不生效，只有非思考模式才带上
                    body.put("temperature", 0.7);
                }

                // 联网搜索：只声明工具，搜不搜由模型根据提问判断
                if (webSearch) {
                    JSONArray tools = new JSONArray();
                    JSONObject tool = new JSONObject();
                    tool.put("type", TOOL_WEB_SEARCH);
                    tools.put(tool);
                    body.put("tools", tools);
                }

                Request request = new Request.Builder()
                        .url(URL)
                        .addHeader("Authorization", "Bearer " + API_KEY)
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Accept", "application/json")
                        .post(RequestBody.create(body.toString(), JSON_TYPE))
                        .build();

                try (Response response = client.newCall(request).execute()) {
                    String raw = response.body() != null ? response.body().string() : "";
                    if (!response.isSuccessful()) {
                        error = parseError(response.code(), raw);
                    } else {
                        JSONObject json = new JSONObject(raw);
                        JSONArray choices = json.optJSONArray("choices");
                        if (choices == null || choices.length() == 0) {
                            error = "模型没有返回内容，稍后再试";
                        } else {
                            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
                            if (message == null) {
                                error = "模型没有返回内容，稍后再试";
                            } else {
                                content = message.optString("content", "");
                                reasoning = collectReasoning(message);
                                sources = collectSources(message, webSearch);
                                // 生成失败时响应体里带 error（HTTP 仍是 200）
                                JSONObject failed = message.optJSONObject("error");
                                if (failed != null && (content == null || content.isEmpty())) {
                                    error = "模型生成中断了，重发一次试试";
                                }
                            }
                        }
                    }
                }
            } catch (IOException e) {
                error = "网络不通或请求超时，检查一下网络再试";
            } catch (Exception e) {
                error = "请求出错：" + e.getClass().getSimpleName();
            }

            final String fContent = content;
            final String fReasoning = reasoning;
            final List<Source> fSources = sources;
            final String fError = error;
            mainHandler.post(() -> {
                if (fError != null) {
                    callback.onError(fError);
                } else {
                    callback.onSuccess(fContent == null ? "" : fContent,
                            fReasoning == null ? "" : fReasoning,
                            fSources == null ? new ArrayList<>() : fSources);
                }
            });
        });
    }

    /**
     * 把思考过程拼起来：
     * 前几步的思考在 server_tool_calls[].reasoning_content，
     * 最后一步的思考在 message.reasoning_content。
     */
    private static String collectReasoning(JSONObject message) {
        StringBuilder sb = new StringBuilder();
        JSONArray steps = message.optJSONArray("server_tool_calls");
        if (steps != null) {
            for (int i = 0; i < steps.length(); i++) {
                JSONObject step = steps.optJSONObject(i);
                if (step == null) continue;
                String r = step.optString("reasoning_content", "");
                if (!r.trim().isEmpty()) {
                    if (sb.length() > 0) sb.append("\n\n");
                    sb.append(r.trim());
                }
            }
        }
        String last = message.optString("reasoning_content", "");
        if (!last.trim().isEmpty()) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(last.trim());
        }
        return sb.toString();
    }

    /**
     * 整理联网来源：
     * 1. 先用 annotations 里的 url_citation（模型真正引用的，最相关）；
     * 2. 模型没给引用但确实搜过，就退回到 server_tool_calls 里的搜索结果；
     * 3. 标题/摘要/站点从搜索结果与调用方记录里补齐。
     */
    private static List<Source> collectSources(JSONObject message, boolean webSearch) {
        List<Source> out = new ArrayList<>();
        if (!webSearch) return out;

        // 先把服务端给的展示信息按 url 建索引
        Map<String, JSONObject> meta = new LinkedHashMap<>();
        JSONArray steps = message.optJSONArray("server_tool_calls");
        if (steps != null) {
            for (int i = 0; i < steps.length(); i++) {
                JSONObject step = steps.optJSONObject(i);
                if (step == null) continue;
                JSONArray calls = step.optJSONArray("calls");
                if (calls == null) continue;
                for (int j = 0; j < calls.length(); j++) {
                    JSONObject call = calls.optJSONObject(j);
                    if (call == null) continue;
                    JSONArray list = call.optJSONArray("sources");
                    if (list != null) {
                        for (int k = 0; k < list.length(); k++) {
                            JSONObject src = list.optJSONObject(k);
                            if (src == null) continue;
                            String u = src.optString("url", "");
                            if (!u.isEmpty()) meta.put(u, src);
                        }
                    }
                    JSONObject page = call.optJSONObject("page");
                    if (page != null) {
                        String u = page.optString("url", "");
                        if (!u.isEmpty()) meta.put(u, page);
                    }
                }
            }
        }

        // 引用优先
        Map<String, Source> picked = new LinkedHashMap<>();
        JSONArray annotations = message.optJSONArray("annotations");
        if (annotations != null) {
            for (int i = 0; i < annotations.length(); i++) {
                JSONObject ann = annotations.optJSONObject(i);
                if (ann == null) continue;
                JSONObject cite = ann.optJSONObject("url_citation");
                if (cite == null) continue;
                String u = cite.optString("url", "");
                if (u.isEmpty() || picked.containsKey(u)) continue;
                Source s = new Source();
                s.url = u;
                s.title = cite.optString("title", "");
                fill(s, meta.get(u));
                picked.put(u, s);
            }
        }

        // 没有引用但搜过，就把搜索结果列出来
        if (picked.isEmpty()) {
            for (Map.Entry<String, JSONObject> entry : meta.entrySet()) {
                Source s = new Source();
                s.url = entry.getKey();
                fill(s, entry.getValue());
                if (!s.title.isEmpty()) picked.put(entry.getKey(), s);
            }
        }

        for (Source s : picked.values()) {
            if (out.size() >= MAX_SOURCES) break;
            if (s.title == null || s.title.trim().isEmpty()) {
                s.title = s.site != null && !s.site.isEmpty() ? s.site : s.url;
            }
            if (s.site == null || s.site.trim().isEmpty()) {
                s.site = hostOf(s.url);
            }
            out.add(s);
        }
        return out;
    }

    /** 用服务端展示信息补齐标题、摘要、站点 */
    private static void fill(Source s, JSONObject info) {
        if (info == null) {
            if (s.site == null || s.site.isEmpty()) s.site = hostOf(s.url);
            return;
        }
        String title = info.optString("title", "");
        if (title != null && !title.isEmpty()) s.title = title;
        String snippet = info.optString("snippet", "");
        if (snippet != null && !snippet.isEmpty()) s.snippet = snippet;
        String site = info.optString("site_name", "");
        if (site != null && !site.isEmpty()) {
            s.site = site;
        } else {
            s.site = hostOf(s.url);
        }
    }

    /** 从链接里取域名，去掉 www. 前缀，太长时截断 */
    private static String hostOf(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return "";
            if (host.startsWith("www.")) host = host.substring(4);
            return host;
        } catch (Exception e) {
            return "";
        }
    }

    /** 把接口返回的错误体翻译成一句人话 */
    private static String parseError(int code, String raw) {
        String detail = null;
        try {
            JSONObject json = new JSONObject(raw);
            JSONObject err = json.optJSONObject("error");
            if (err != null) {
                detail = err.optString("message", null);
            }
        } catch (Exception ignored) {
        }
        if (code == 401) {
            return "API Key 无效，检查一下 DeepSeekApi 里内置的 key";
        }
        if (code == 402) {
            return "账户余额不足，请到 DeepSeek 平台充值后再试";
        }
        if (code == 429) {
            return "请求太频繁，缓一下再试";
        }
        if (code >= 500) {
            return "DeepSeek 服务暂时不可用，稍后再试";
        }
        if (code == 400 && detail != null && detail.contains("tool")) {
            return "联网搜索参数不被接受：" + detail;
        }
        return detail != null ? detail : ("请求失败（HTTP " + code + "）");
    }
}
