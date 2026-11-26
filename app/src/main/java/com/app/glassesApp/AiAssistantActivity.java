package com.app.glassesApp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import room.ChatMessageEntity;
import room.ChatSessionEntity;
import utils.DBHelper;
import utils.DeepSeekApi;
import com.app.glassesApp.nav.LocationHelper;
import com.app.glassesApp.nav.LocationPrefs;

/**
 * AI 助手页面
 *
 * 左侧抽屉：新建对话 + 会话列表（每行可删除），可侧滑拉出
 * 主区：顶部（菜单 + 标题 + 清空）+ 消息流 + 输入区（联网搜索 / 深度思考 / 图片 / 麦克风 / 发送）
 *
 * 数据：会话与消息全部落在 Room（chat_sessions / chat_messages），
 *      下次启动或切回某个会话时从数据库恢复；
 * 模型：DeepSeek 对话补全接口，多轮对话带上当前会话的历史；
 * 思考模式：由「深度思考」开关控制，开启后调用 thinking={"type":"enabled"}，
 *          并把返回的 reasoning_content 显示在气泡上方；
 * 联网搜索：由「联网搜索」开关控制，开启后在 tools 里声明 deepseek_web_search，
 *          由模型自行判断要不要搜，搜到的来源在回答下方列出来，可点击打开。
 */
public class AiAssistantActivity extends AppCompatActivity {

    /** 气泡最宽占屏宽的比例 */
    private static final float BUBBLE_MAX_RATIO = 0.74f;
    /** 抽屉最宽占屏宽的比例 */
    private static final float DRAWER_MAX_RATIO = 0.82f;
    /** 开关的本地存储 */
    private static final String PREFS_NAME = "ai_assistant";
    private static final String KEY_WEB_SEARCH = "web_search_on";
    private static final String KEY_THINKING = "thinking_on";
    /** 屏幕左侧多宽开始右滑可以拉出抽屉（避开系统的边缘返回手势区） */
    private static final int SWIPE_EDGE_DP = 28;
    /** 判定为横滑的最小距离 */
    private static final int SWIPE_THRESHOLD_DP = 48;
    /** 会话标题最多取提问的前多少个字 */
    private static final int TITLE_MAX = 20;
    /** 思考过程默认折叠成几行 */
    private static final int REASON_COLLAPSED_LINES = 4;

    /** 内存里的一条消息（reasoning 只有思考模式才有，sources 只有联网搜索才有） */
    private static class Message {
        long id;
        String text;
        String reasoning;
        List<DeepSeekApi.Source> sources;
        boolean mine;
        boolean pending;
        boolean error;
    }

    /** 内存里的一个会话，dbId 对应 chat_sessions.id */
    private static class Chat {
        long dbId;
        String title;
        boolean loaded;
        /** 每次清空 +1，用来丢弃清空前发出的那条请求的迟到结果 */
        long token;
        final List<Message> messages = new ArrayList<>();
    }

    private final List<Chat> chats = new ArrayList<>();
    private Chat current;

    private LinearLayout msgList;
    private LinearLayout chatList;
    private ScrollView msgScroll;
    private EditText etInput;
    private View drawerPanel;
    private View scrim;

    private LinearLayout btnWebSearch;
    private TextView tvSearchLabel;
    private ImageView ivSearchIcon;
    private LinearLayout btnThinking;
    private TextView tvThinkLabel;
    private ImageView ivThinkIcon;

    private SharedPreferences prefs;
    /** 联网搜索开关，记住上次选择；打开后在请求里声明联网工具，搜不搜由模型判断 */
    private boolean webSearchOn = true;
    /** 深度思考开关，记住上次选择，决定是否走 thinking 模式 */
    private boolean thinkingOn = false;

    private DBHelper db;
    private DeepSeekApi api;
    /** 是否有一条请求在路上 */
    private boolean sending;

    private int bubbleMaxWidth;
    private int drawerWidthPx;
    private boolean drawerOpen;

    private float downX;
    private float downY;
    private boolean swipeTracking;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_ai);

        msgList = findViewById(R.id.msgList);
        chatList = findViewById(R.id.chatList);
        msgScroll = findViewById(R.id.msgScroll);
        etInput = findViewById(R.id.etInput);
        drawerPanel = findViewById(R.id.drawerPanel);
        scrim = findViewById(R.id.scrim);

        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        bubbleMaxWidth = (int) (screenWidth * BUBBLE_MAX_RATIO);
        drawerWidthPx = Math.min(dp(304), (int) (screenWidth * DRAWER_MAX_RATIO));

        ViewGroup.LayoutParams lp = drawerPanel.getLayoutParams();
        lp.width = drawerWidthPx;
        drawerPanel.setLayoutParams(lp);
        drawerPanel.setTranslationX(-drawerWidthPx);

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        db = DBHelper.getInstance(this);
        api = DeepSeekApi.getInstance();

        syncAiContext();

        applyWindowInsets();
        bindClicks();
        applySwitchStates();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawerOpen) {
                    closeDrawer();
                } else {
                    finish();
                }
            }
        });

        loadSessions();

        // 让眼镜同步切到 AI 屏（协议 6.3：0x12，cmd=0xFF，屏幕 ID=4）
        utils.BleManager.getInstance(this).switchScreen(utils.R1Protocol.SCREEN_AI);
    }

    /**
     * 把「今天几号」和「用户在哪个城市」同步给模型。
     * 联网搜索在服务端执行，工具声明里没有位置参数，模型只有知道城市才不会瞎猜。
     */
    private void syncAiContext() {
        String city = LocationPrefs.getCity(this);
        api.setUserContext(city, formatToday());
        if (!city.isEmpty()) {
            return;
        }
        boolean granted =
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED
                        || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            Log.d("AI", "没有定位权限，城市未知，交给模型反问");
            return;
        }
        LocationHelper.initLocation(this, (ok, c, lat, lon) -> runOnUiThread(() -> {
            if (ok && c != null && !c.isEmpty()) {
                api.setUserContext(c, formatToday());
                Log.d("AI", "城市已同步: " + c);
            }
        }));
    }

    private String formatToday() {
        return new SimpleDateFormat("yyyy年M月d日 EEEE", Locale.CHINA).format(new Date());
    }

    private void bindClicks() {
        findViewById(R.id.btnMenu).setOnClickListener(v -> openDrawer());
        scrim.setOnClickListener(v -> closeDrawer());
        findViewById(R.id.btnNewChat).setOnClickListener(v -> createChat());
        findViewById(R.id.btnClear).setOnClickListener(v -> clearCurrent());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnPicture).setOnClickListener(v -> notReady());// 上传图片入口
        findViewById(R.id.btnMic).setOnClickListener(v -> notReady());// 语音识别入口

        btnWebSearch = findViewById(R.id.btnWebSearch);
        tvSearchLabel = findViewById(R.id.tvSearchLabel);
        ivSearchIcon = findViewById(R.id.ivSearchIcon);
        btnThinking = findViewById(R.id.btnThinking);
        tvThinkLabel = findViewById(R.id.tvThinkLabel);
        ivThinkIcon = findViewById(R.id.ivThinkIcon);

        btnWebSearch.setOnClickListener(v -> {
            webSearchOn = !webSearchOn;
            prefs.edit().putBoolean(KEY_WEB_SEARCH, webSearchOn).apply();
            applySwitchStates();
        });
        btnThinking.setOnClickListener(v -> {
            thinkingOn = !thinkingOn;
            prefs.edit().putBoolean(KEY_THINKING, thinkingOn).apply();
            applySwitchStates();
        });
    }

    /** 让内容避开状态栏，输入区随软键盘上移 */
    private void applyWindowInsets() {
        final View root = findViewById(R.id.aiRoot);
        final int baseTop = root.getPaddingTop();
        final int baseBottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottom = Math.max(bars.bottom, ime.bottom);
            v.setPadding(v.getPaddingLeft(), baseTop + bars.top, v.getPaddingRight(), baseBottom + bottom);
            return insets;
        });
    }

    /** 两个开关的开/关外观保持一致 */
    private void applySwitchStates() {
        webSearchOn = prefs.getBoolean(KEY_WEB_SEARCH, true);
        thinkingOn = prefs.getBoolean(KEY_THINKING, false);

        btnWebSearch.setBackgroundResource(webSearchOn
                ? R.drawable.bg_search_chip_on
                : R.drawable.bg_search_chip);
        tvSearchLabel.setTextColor(webSearchOn ? 0xFF4C8DFF : 0xFF6B7A90);
        tvSearchLabel.setTypeface(null, webSearchOn ? Typeface.BOLD : Typeface.NORMAL);
        ivSearchIcon.setColorFilter(webSearchOn ? 0xFF4C8DFF : 0xFF8C97A8);

        btnThinking.setBackgroundResource(thinkingOn
                ? R.drawable.bg_search_chip_on
                : R.drawable.bg_search_chip);
        tvThinkLabel.setTextColor(thinkingOn ? 0xFF4C8DFF : 0xFF6B7A90);
        tvThinkLabel.setTypeface(null, thinkingOn ? Typeface.BOLD : Typeface.NORMAL);
        ivThinkIcon.setColorFilter(thinkingOn ? 0xFF4C8DFF : 0xFF8C97A8);
    }

    // ===================== 会话（数据库） =====================

    /** 从数据库读出全部会话；一条都没有就先建一个空会话 */
    private void loadSessions() {
        db.getChatSessions((list, error) -> {
            if (isFinishing() || isDestroyed()) return;
            chats.clear();
            if (list != null) {
                for (ChatSessionEntity session : list) {
                    Chat chat = new Chat();
                    chat.dbId = session.getId();
                    chat.title = session.getTitle();
                    chats.add(chat);
                }
            }
            if (chats.isEmpty()) {
                createChat();
            } else {
                selectChat(chats.get(0));
            }
            renderChatList();
        });
    }

    private void selectChat(Chat chat) {
        current = chat;
        renderChatList();
        if (chat.loaded) {
            renderMessages();
            return;
        }
        // 还没读过消息：先清空界面，读完再画，避免先闪一句欢迎语
        msgList.removeAllViews();
        db.getChatMessages(chat.dbId, (list, error) -> {
            if (isFinishing() || isDestroyed()) return;
            chat.messages.clear();
            if (list != null) {
                for (ChatMessageEntity entity : list) {
                    Message m = new Message();
                    m.id = entity.getId();
                    m.text = entity.getContent();
                    m.reasoning = entity.getReasoning();
                    m.sources = parseSources(entity.getSources());
                    m.mine = "user".equals(entity.getRole());
                    chat.messages.add(m);
                }
            }
            chat.loaded = true;
            if (current == chat) {
                renderMessages();
            }
        });
    }

    private void renderChatList() {
        chatList.removeAllViews();
        for (Chat chat : chats) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_ai_chat_row, chatList, false);
            TextView title = row.findViewById(R.id.tvRowTitle);
            ImageView icon = row.findViewById(R.id.ivRowIcon);
            View delete = row.findViewById(R.id.btnRowDelete);
            boolean active = chat == current;

            title.setText(chat.title);
            title.setTextColor(active ? 0xFF1A2430 : 0xFF4A5568);
            title.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            icon.setColorFilter(active ? 0xFF4C8DFF : 0xFF8C97A8);
            if (active) {
                row.setBackgroundResource(R.drawable.bg_drawer_item_on);
            }
            row.setOnClickListener(v -> {
                selectChat(chat);
                closeDrawer();
            });
            delete.setOnClickListener(v -> confirmDelete(chat));
            chatList.addView(row);
        }
    }

    /** 新建一个会话，先落库再进界面 */
    private void createChat() {
        long now = System.currentTimeMillis();
        ChatSessionEntity session = new ChatSessionEntity();
        session.setTitle(getString(R.string.ai_new_chat_title));
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        db.insertChatSession(session, (id, error) -> {
            if (error != null || id == null) {
                Toast.makeText(this, R.string.ai_session_create_fail, Toast.LENGTH_SHORT).show();
                return;
            }
            Chat chat = new Chat();
            chat.dbId = id;
            chat.title = getString(R.string.ai_new_chat_title);
            chat.loaded = true;
            chats.add(0, chat);
            selectChat(chat);
            renderChatList();
            closeDrawer();
        });
    }

    private void confirmDelete(Chat chat) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.ai_delete_chat)
                .setMessage(R.string.ai_delete_chat_desc)
                .setNegativeButton(R.string.ai_cancel, null)
                .setPositiveButton(R.string.ai_delete, (d, w) -> deleteChat(chat))
                .show();
    }

    /** 删除会话：连带删掉它下面的消息 */
    private void deleteChat(Chat chat) {
        chat.token++; // 让这个人还在路上的回答别再写回已删掉的会话
        db.deleteChatSession(chat.dbId, (result, error) -> {
            if (error != null) {
                Toast.makeText(this, R.string.ai_session_create_fail, Toast.LENGTH_SHORT).show();
                return;
            }
            chats.remove(chat);
            if (current == chat) {
                current = null;
                if (!chats.isEmpty()) {
                    selectChat(chats.get(0));
                } else {
                    createChat();
                }
            }
            renderChatList();
        });
    }

    /** 清空当前对话：内存与数据库一起清 */
    private void clearCurrent() {
        if (current == null) return;
        final Chat chat = current;
        // 清空后，清空前发出去的那条请求即使回来也不再写进这个会话
        chat.token++;
        chat.messages.clear();
        renderMessages();
        db.clearChatMessages(chat.dbId, (deleted, error) ->
                Toast.makeText(this, error == null
                        ? R.string.ai_cleared : R.string.ai_msg_load_fail,
                        Toast.LENGTH_SHORT).show());
    }

    // ===================== 消息渲染 =====================

    private void renderMessages() {
        if (current == null || !current.loaded) return;
        msgList.removeAllViews();
        if (current.messages.isEmpty()) {
            addBubble(getString(R.string.ai_greeting), null, null, false, false, false);
        } else {
            for (Message message : current.messages) {
                addBubble(message.text, message.reasoning, message.sources, message.mine,
                        message.pending, message.error);
            }
        }
        scrollToBottom();
    }

    private void addBubble(String text, String reasoning, List<DeepSeekApi.Source> sources,
                           boolean mine, boolean pending, boolean error) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_chat_message, msgList, false);
        LinearLayout rowLayout = row.findViewById(R.id.msgRow);
        TextView avatar = row.findViewById(R.id.tvAvatar);
        LinearLayout box = row.findViewById(R.id.bubbleBox);
        TextView bubble = row.findViewById(R.id.tvBubble);
        TextView tvReason = row.findViewById(R.id.tvReasoning);
        View divider = row.findViewById(R.id.vReasonDivider);
        View srcDivider = row.findViewById(R.id.vSourceDivider);
        TextView srcTitle = row.findViewById(R.id.tvSourceTitle);
        LinearLayout srcList = row.findViewById(R.id.sourceList);

        // 宽度上限给到里面的文字，气泡背景自然跟着收窄
        int textMax = Math.max(dp(80), bubbleMaxWidth - dp(28));
        bubble.setMaxWidth(textMax);
        tvReason.setMaxWidth(textMax);

        bubble.setText(text);
        tvReason.setVisibility(View.GONE);
        divider.setVisibility(View.GONE);
        srcDivider.setVisibility(View.GONE);
        srcTitle.setVisibility(View.GONE);
        srcList.setVisibility(View.GONE);
        srcList.removeAllViews();

        if (mine) {
            avatar.setVisibility(View.GONE);
            rowLayout.setGravity(Gravity.END);
            box.setBackgroundResource(R.drawable.bg_ai_bubble_mine);
            bubble.setTextColor(0xFFFFFFFF);
        } else if (error) {
            box.setBackgroundResource(R.drawable.bg_ai_bubble_error);
            bubble.setTextColor(0xFFD14343);
        } else if (pending) {
            bubble.setTextColor(0xFF8C97A8);
            bubble.setTypeface(null, Typeface.ITALIC);
        }

        if (!mine && !TextUtils.isEmpty(reasoning) && reasoning.trim().length() > 0) {
            final String full = reasoning.trim();
            tvReason.setText(full);
            tvReason.setMaxLines(REASON_COLLAPSED_LINES);
            tvReason.setEllipsize(TextUtils.TruncateAt.END);
            tvReason.setVisibility(View.VISIBLE);
            divider.setVisibility(View.VISIBLE);
            // 点了就在「4 行摘要」和「完整思维链」之间切换
            tvReason.setOnClickListener(v -> {
                boolean collapsed = tvReason.getMaxLines() == REASON_COLLAPSED_LINES;
                tvReason.setMaxLines(collapsed ? Integer.MAX_VALUE : REASON_COLLAPSED_LINES);
                tvReason.setEllipsize(collapsed ? null : TextUtils.TruncateAt.END);
                v.requestLayout();
            });
        }

        // 联网来源：回答下面逐条列出来，点一条用浏览器打开
        if (!mine && !pending && !error && sources != null && !sources.isEmpty()) {
            srcDivider.setVisibility(View.VISIBLE);
            srcTitle.setVisibility(View.VISIBLE);
            srcTitle.setText(getString(R.string.ai_sources_count, sources.size()));
            srcList.setVisibility(View.VISIBLE);

            int linkMax = Math.max(dp(80), textMax - dp(22));
            for (DeepSeekApi.Source s : sources) {
                if (s == null || TextUtils.isEmpty(s.url)) continue;
                View item = LayoutInflater.from(this)
                        .inflate(R.layout.item_source_link, srcList, false);
                TextView index = item.findViewById(R.id.tvLinkIndex);
                TextView linkTitle = item.findViewById(R.id.tvLinkTitle);
                TextView linkSite = item.findViewById(R.id.tvLinkSite);

                index.setText(String.valueOf(srcList.getChildCount() + 1));
                linkTitle.setText(TextUtils.isEmpty(s.title) ? s.url : s.title);
                linkTitle.setMaxWidth(linkMax);
                linkSite.setText(TextUtils.isEmpty(s.site) ? "" : s.site);
                linkSite.setMaxWidth(linkMax);
                item.setOnClickListener(v -> openLink(s.url));
                srcList.addView(item);
            }
        }

        msgList.addView(row);
    }

    /** 打开一条来源链接，没有浏览器就给个提示 */
    private void openLink(String url) {
        if (TextUtils.isEmpty(url)) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.ai_open_link_fail, Toast.LENGTH_SHORT).show();
        }
    }

    /** 来源列表与数据库之间的 JSON 互转 */
    private String sourcesToJson(List<DeepSeekApi.Source> sources) {
        if (sources == null || sources.isEmpty()) return "";
        JSONArray arr = new JSONArray();
        for (DeepSeekApi.Source s : sources) {
            if (s == null) continue;
            JSONObject one = new JSONObject();
            try {
                one.put("title", s.title == null ? "" : s.title);
                one.put("url", s.url == null ? "" : s.url);
                one.put("site", s.site == null ? "" : s.site);
                one.put("snippet", s.snippet == null ? "" : s.snippet);
            } catch (Exception ignored) {
            }
            arr.put(one);
        }
        return arr.toString();
    }

    private List<DeepSeekApi.Source> parseSources(String json) {
        List<DeepSeekApi.Source> out = new ArrayList<>();
        if (TextUtils.isEmpty(json)) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject one = arr.optJSONObject(i);
                if (one == null) continue;
                DeepSeekApi.Source s = new DeepSeekApi.Source();
                s.title = one.optString("title", "");
                s.url = one.optString("url", "");
                s.site = one.optString("site", "");
                s.snippet = one.optString("snippet", "");
                out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void scrollToBottom() {
        msgScroll.post(() -> msgScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ===================== 发送 =====================

    private void send() {
        if (current == null || !current.loaded) return;
        if (sending) {
            Toast.makeText(this, R.string.ai_wait_reply, Toast.LENGTH_SHORT).show();
            return;
        }
        final String text = etInput.getText().toString().trim();
        if (text.isEmpty()) return;

        final Chat chat = current;
        final boolean isFirst = chat.messages.isEmpty();
        final long token = chat.token;
        sending = true;

        etInput.setText("");

        // 第一条提问顺便当会话标题
        if (isFirst) {
            chat.title = text.length() > TITLE_MAX
                    ? text.substring(0, TITLE_MAX) + "…" : text;
            ChatSessionEntity session = new ChatSessionEntity();
            session.setId(chat.dbId);
            session.setTitle(chat.title);
            session.setUpdatedAt(System.currentTimeMillis());
            db.updateChatSession(session, (result, error) -> { });
            renderChatList();
        }

        // 1. 用户消息：先在界面显示，同时落库
        final Message userMsg = new Message();
        userMsg.text = text;
        userMsg.mine = true;
        chat.messages.add(userMsg);
        if (current == chat) {
            renderMessages();
        }

        ChatMessageEntity userEntity = new ChatMessageEntity();
        userEntity.setSessionId(chat.dbId);
        userEntity.setRole("user");
        userEntity.setContent(text);
        userEntity.setReasoning("");
        userEntity.setCreatedAt(System.currentTimeMillis());
        db.insertChatMessage(userEntity, (id, error) -> {
            if (id != null) userMsg.id = id;
        });

        // 协议 6.7：人声/提问文字用 0x16 先发到眼镜
        runOnUiThread(() -> utils.BleManager.getInstance(this).sendAiHumanText(text));

        // 2. 先放一条等待提示，拿到回复再替换
        final Message pendingMsg = new Message();
        pendingMsg.text = getString(webSearchOn
                ? (thinkingOn ? R.string.ai_search_thinking_hint : R.string.ai_searching_hint)
                : (thinkingOn ? R.string.ai_thinking_hint : R.string.ai_thinking_hint));
        pendingMsg.pending = true;
        chat.messages.add(pendingMsg);
        if (current == chat) {
            renderMessages();
        }

        // 3. 把当前会话的历史拼成 messages（跳过占位气泡、错误提示）
        List<DeepSeekApi.Msg> history = new ArrayList<>();
        for (Message m : chat.messages) {
            if (m == pendingMsg || m.pending || m.error) continue;
            if (TextUtils.isEmpty(m.text)) continue;
            history.add(new DeepSeekApi.Msg(m.mine ? "user" : "assistant", m.text));
        }

        // 4. 发请求：联网开关只负责声明工具，搜不搜由模型自己判断
        final boolean useSearch = webSearchOn;
        final boolean useThinking = thinkingOn;
        api.chat(history, useThinking, useSearch, new DeepSeekApi.Callback() {
            @Override
            public void onSuccess(String content, String reasoning,
                                  List<DeepSeekApi.Source> sources) {
                sending = false;
                if (chat.token != token) return; // 期间清空过，这条结果丢掉
                chat.messages.remove(pendingMsg);

                Message answer = new Message();
                answer.text = TextUtils.isEmpty(content)
                        ? getString(R.string.ai_model_empty) : content;
                answer.reasoning = reasoning;
                answer.sources = sources;
                chat.messages.add(answer);

                // 协议 6.8：AI 回复文字用 0x17 发到眼镜
                final String replyForGlasses = answer.text;
                runOnUiThread(() -> utils.BleManager.getInstance(AiAssistantActivity.this)
                        .sendAiReplyText(replyForGlasses));

                // 落库
                ChatMessageEntity entity = new ChatMessageEntity();
                entity.setSessionId(chat.dbId);
                entity.setRole("assistant");
                entity.setContent(answer.text);
                entity.setReasoning(reasoning == null ? "" : reasoning);
                entity.setSources(sourcesToJson(sources));
                entity.setCreatedAt(System.currentTimeMillis());
                db.insertChatMessage(entity, (id, error) -> {
                    if (id != null) answer.id = id;
                });

                ChatSessionEntity session = new ChatSessionEntity();
                session.setId(chat.dbId);
                session.setTitle(chat.title);
                session.setUpdatedAt(System.currentTimeMillis());
                db.updateChatSession(session, (result, error) -> { });

                if (current == chat) {
                    renderMessages();
                }
            }

            @Override
            public void onError(String message) {
                sending = false;
                if (chat.token != token) return;
                chat.messages.remove(pendingMsg);
                pendingMsg.pending = false;
                pendingMsg.error = true;
                pendingMsg.text = message;
                chat.messages.add(pendingMsg);
                if (current == chat) {
                    renderMessages();
                }
            }
        });
    }

    private void notReady() {
        Toast.makeText(this, R.string.ai_not_ready, Toast.LENGTH_SHORT).show();
    }

    // ===================== 抽屉 =====================

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        hideKeyboard();
        if (etInput.hasFocus()) {
            etInput.clearFocus();
        }
        renderChatList();
        drawerPanel.setVisibility(View.VISIBLE);
        scrim.setVisibility(View.VISIBLE);
        drawerPanel.animate()
                .translationX(0f)
                .setDuration(240)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        scrim.animate().alpha(1f).setDuration(240).start();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        drawerPanel.animate()
                .translationX(-drawerWidthPx)
                .setDuration(200)
                .withEndAction(() -> drawerPanel.setVisibility(View.GONE))
                .start();
        scrim.animate()
                .alpha(0f)
                .setDuration(200)
                .withEndAction(() -> scrim.setVisibility(View.GONE))
                .start();
    }

    /** 收起软键盘 */
    private void hideKeyboard() {
        View focus = getCurrentFocus();
        View target = focus != null ? focus : etInput;
        if (target == null || target.getWindowToken() == null) return;
        InputMethodManager imm =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(target.getWindowToken(), 0);
        }
    }

    /** 屏幕左边缘右滑拉出抽屉，抽屉打开时左滑收起 */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                // 抽屉打开时任意位置左滑可关；关着时从左侧（避开系统边缘手势）在消息区右滑可开
                swipeTracking = drawerOpen
                        || (downX > dp(SWIPE_EDGE_DP)
                        && downY < getResources().getDisplayMetrics().heightPixels * 0.78f);
                break;
            case MotionEvent.ACTION_MOVE:
                if (swipeTracking) {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > dp(SWIPE_THRESHOLD_DP)) {
                        if (dx > 0 && !drawerOpen) {
                            openDrawer();
                        } else if (dx < 0 && drawerOpen) {
                            closeDrawer();
                        }
                        swipeTracking = false;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                swipeTracking = false;
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
