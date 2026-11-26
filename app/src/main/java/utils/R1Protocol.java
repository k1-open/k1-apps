package utils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * K1 智能眼镜 BLE GATT 通信协议（版本 1.11）
 *
 * 通用帧格式：
 *   Byte0    Byte1      Byte2-3       Byte4...N-1    Byte N
 *   STX 0xAA FrameType PayloadLen(LE u16) Payload    Checksum(XOR)
 *
 * 多字节数值使用小端（Little Endian）；字符串 UTF-8 逐字节传输。
 */
public class R1Protocol {

    // ===================== 帧类型 =====================
    public static final int FT_VOICE_CMD        = 0x01; // FW→APP 语音指令
    public static final int FT_DEVICE_STATUS    = 0x02; // FW→APP 设备状态
    public static final int FT_ACK              = 0x03; // FW→APP ACK
    public static final int FT_NAV_DATA         = 0x10; // APP→FW 导航数据
    public static final int FT_MESSAGE          = 0x11; // APP→FW 消息通知
    public static final int FT_CONTROL_CMD      = 0x12; // APP→FW 控制指令
    public static final int FT_HEALTH_DATA      = 0x13; // APP→FW 健康数据
    public static final int FT_TIME_SYNC        = 0x14; // APP→FW 时间同步
    public static final int FT_TRANSLATE_TEXT   = 0x15; // APP→FW 翻译结果
    public static final int FT_AI_HUMAN_TEXT    = 0x16; // APP→FW AI 人声文字
    public static final int FT_AI_REPLY_TEXT    = 0x17; // APP→FW AI 回复文字
    public static final int FT_DELIVERY_ORDER   = 0x18; // APP→FW 外卖订单
    public static final int FT_DELIVERY_STATE   = 0x19; // FW→APP 外卖状态
    public static final int FT_TRANSCRIBE_TEXT  = 0x1A; // APP→FW 转录结果
    public static final int FT_TELEPROMPT_TEXT  = 0x1B; // APP→FW 提词器文字
    public static final int FT_HEARTBEAT        = 0x20; // 双向 心跳
    public static final int FT_AUDIO_DATA       = 0x40; // FW→APP 音频流

    // ===================== 导航动作 nav_action =====================
    public static final int NAV_STRAIGHT     = 0;
    public static final int NAV_LEFT         = 1;
    public static final int NAV_RIGHT        = 2;
    public static final int NAV_LEFT_UTURN   = 3;
    public static final int NAV_RIGHT_UTURN  = 4;
    public static final int NAV_SLIGHT_LEFT  = 5;
    public static final int NAV_SLIGHT_RIGHT = 6;
    public static final int NAV_ARRIVE       = 7;
    public static final int NAV_ROUNDABOUT   = 8;
    public static final int NAV_REPLAN       = 0xFE;
    public static final int NAV_IDLE         = 0xFF;

    // ===================== 控制指令 cmd =====================
    public static final int CMD_BRIGHTNESS    = 0x01;
    public static final int CMD_SCREEN_OFF    = 0x02;
    public static final int CMD_SCREEN_ON     = 0x03;
    public static final int CMD_DND_ON        = 0x04;
    public static final int CMD_DND_OFF       = 0x05;
    public static final int CMD_VOLUME        = 0x06;
    public static final int CMD_REBOOT        = 0x07;
    public static final int CMD_FACTORY_RESET = 0x08;
    public static final int CMD_VOICE_ACK     = 0x09; // 语音指令执行（回传眼镜）
    public static final int CMD_SCREEN_SWITCH = 0xFF; // 切屏

    // 屏幕 ID（切屏 value），对应协议 6.3 的切屏表
    // 1 启动页 / 2 蓝牙 / 3 仪表盘 / 4 AI / 5 来电 / 6 导航 / 7 外卖-接单
    // 8 外卖-取单 / 9 翻译 / 10 转写 / 11 功能列表 / 12 功能列表主页 / 13 提词器
    public static final int SCREEN_LAUNCH       = 1;
    public static final int SCREEN_BLUETOOTH    = 2;
    public static final int SCREEN_DASHBOARD    = 3;
    public static final int SCREEN_AI           = 4;
    public static final int SCREEN_CALL         = 5;
    public static final int SCREEN_NAV          = 6;
    public static final int SCREEN_DELIVERY_PICKUP = 7;
    public static final int SCREEN_DELIVERY_TAKE   = 8;
    public static final int SCREEN_TRANSLATE    = 9;
    public static final int SCREEN_TRANSCRIBE   = 10;
    public static final int SCREEN_FEATURE_LIST = 11;
    public static final int SCREEN_FEATURE_HOME = 12;
    public static final int SCREEN_TELEPROMPT   = 13;

    // 语音指令 ID（5.1 节）
    public static final int VOICE_OPEN_NAV      = 0x03;
    public static final int VOICE_CLOSE_NAV     = 0x04;
    public static final int VOICE_OPEN_TRANSLATE = 0x09;
    public static final int VOICE_CLOSE_TRANSLATE = 0x0A;

    public static final byte STX = (byte) 0xAA;
    public static final int MAX_PAYLOAD = 239;

    private R1Protocol() {}

    // ===================== 通用组帧 =====================
    /**
     * 按第 3 节通用帧格式组帧
     * @param frameType 帧类型
     * @param payload 载荷（可为空）
     * @return 完整帧（5 + payload.length 字节）
     */
    public static byte[] buildFrame(int frameType, byte[] payload) {
        if (payload == null) payload = new byte[0];
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payload 超过 239 字节: " + payload.length);
        }
        byte[] frame = new byte[5 + payload.length];
        frame[0] = STX;
        frame[1] = (byte) (frameType & 0xFF);
        // PayloadLen LE u16
        frame[2] = (byte) (payload.length & 0xFF);
        frame[3] = (byte) ((payload.length >> 8) & 0xFF);
        System.arraycopy(payload, 0, frame, 4, payload.length);
        // Checksum：STX 到 Payload 末字节的 XOR
        int cs = 0;
        for (int i = 0; i < 4 + payload.length; i++) {
            cs ^= (frame[i] & 0xFF);
        }
        frame[4 + payload.length] = (byte) cs;
        return frame;
    }

    // ===================== 6.1 导航数据 0x10 =====================
    /**
     * 导航数据帧（Payload 74 字节）
     */
    public static byte[] buildNavData(int navAction, int speedKmh,
                                      long remainDistanceM, int remainTimeS,
                                      int nextDistM, String roadName) {
        byte[] payload = new byte[74];
        payload[0] = (byte) (navAction & 0xFF);
        payload[1] = (byte) (speedKmh & 0xFF);
        putU32LE(payload, 2, remainDistanceM); // 剩余距离
        putU16LE(payload, 6, remainTimeS);    // 剩余时间
        putU16LE(payload, 8, nextDistM);      // 下个转弯距离
        // road_name UTF-8, 64B, \0 补齐
        byte[] name = roadName == null ? new byte[0] : roadName.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(name, 0, payload, 10, Math.min(name.length, 64));
        return buildFrame(FT_NAV_DATA, payload);
    }

    // ===================== 6.6 翻译结果 0x15 =====================
    /**
     * 翻译结果帧：src + \0 + dst，变长 ≤244
     */
    public static byte[] buildTranslateText(String src, String dst) {
        byte[] s = src == null ? new byte[0] : src.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] d = dst == null ? new byte[0] : dst.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (s.length + 1 + d.length > MAX_PAYLOAD) {
            // 超长时截断译文，保证一帧下发
            int maxDst = MAX_PAYLOAD - s.length - 1;
            if (maxDst <= 0) {
                d = new byte[0];
            } else {
                byte[] tmp = new byte[maxDst];
                System.arraycopy(d, 0, tmp, 0, maxDst);
                d = tmp;
            }
        }
        byte[] payload = new byte[s.length + 1 + d.length];
        System.arraycopy(s, 0, payload, 0, s.length);
        payload[s.length] = 0; // 分隔符
        System.arraycopy(d, 0, payload, s.length + 1, d.length);
        return buildFrame(FT_TRANSLATE_TEXT, payload);
    }

    // ===================== 6.3 控制指令 0x12 =====================
    /**
     * 控制指令帧（Payload 4 字节：cmd + value + reserved 2B）
     */
    public static byte[] buildControlCmd(int cmd, int value) {
        byte[] payload = new byte[4];
        payload[0] = (byte) (cmd & 0xFF);
        payload[1] = (byte) (value & 0xFF);
        payload[2] = 0;
        payload[3] = 0;
        return buildFrame(FT_CONTROL_CMD, payload);
    }

    // ===================== 6.5 时间同步 0x14 =====================
    public static byte[] buildTimeSync(long epochSeconds) {
        byte[] payload = new byte[4];
        putU32LE(payload, 0, epochSeconds & 0xFFFFFFFFL);
        return buildFrame(FT_TIME_SYNC, payload);
    }

    // ===================== 7 心跳 0x20 =====================
    public static byte[] buildHeartbeat(boolean pong, int seq) {
        byte[] payload = new byte[3];
        payload[0] = (byte) (pong ? 1 : 0);
        putU16LE(payload, 1, seq);
        return buildFrame(FT_HEARTBEAT, payload);
    }

    // ===================== 6.2 消息通知 0x11 =====================
    public static byte[] buildMessage(int msgType, int callState, String sender, String summary) {
        byte[] payload = new byte[162];
        payload[0] = (byte) (msgType & 0xFF);
        payload[1] = (byte) (callState & 0xFF);
        byte[] s = sender == null ? new byte[0] : sender.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(s, 0, payload, 2, Math.min(s.length, 32));
        byte[] sm = summary == null ? new byte[0] : summary.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(sm, 0, payload, 34, Math.min(sm.length, 128));
        return buildFrame(FT_MESSAGE, payload);
    }

    // ===================== 6.10 转录结果 0x1A =====================
    public static byte[] buildTranscribeText(String speaker, String text) {
        byte[] sp = speaker == null ? new byte[0] : speaker.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] tx = text == null ? new byte[0] : text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] payload = new byte[sp.length + 1 + tx.length];
        System.arraycopy(sp, 0, payload, 0, sp.length);
        payload[sp.length] = 0;
        System.arraycopy(tx, 0, payload, sp.length + 1, tx.length);
        return buildFrame(FT_TRANSCRIBE_TEXT, payload);
    }

    // ===================== 6.11 提词器文字 0x1B =====================
    public static byte[] buildTeleprompterText(String text) {
        byte[] t = text == null ? new byte[0] : text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return buildFrame(FT_TELEPROMPT_TEXT, t);
    }

    // ===================== 6.7 AI 人声文字 0x16 =====================
    /**
     * AI 人声识别文字：human_text，变长 ≤244，与 0x17 相互独立
     */
    public static byte[] buildAiHumanText(String text) {
        return buildFrame(FT_AI_HUMAN_TEXT, fitUtf8(text));
    }

    // ===================== 6.8 AI 回复文字 0x17 =====================
    /**
     * AI 回复文字：reply_text，变长 ≤244
     */
    public static byte[] buildAiReplyText(String text) {
        return buildFrame(FT_AI_REPLY_TEXT, fitUtf8(text));
    }

    /**
     * 一帧最多 239 字节，按 UTF-8 字符边界截断并补省略号，
     * 避免把一个汉字劈成两半导致眼镜端乱码。
     */
    private static byte[] fitUtf8(String text) {
        byte[] raw = text == null ? new byte[0] : text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (raw.length <= MAX_PAYLOAD) return raw;

        byte[] ellipsis = "…".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int limit = MAX_PAYLOAD - ellipsis.length;
        int cut = limit;
        while (cut > 0 && (raw[cut] & 0xC0) == 0x80) {
            cut--;  // 回退到字符起始字节
        }
        byte[] out = new byte[cut + ellipsis.length];
        System.arraycopy(raw, 0, out, 0, cut);
        System.arraycopy(ellipsis, 0, out, cut, ellipsis.length);
        return out;
    }

    // ===================== Notify 帧解析（FW → APP） =====================
    /**
     * 解析一帧（校验 STX/长度/Checksum），返回帧类型；非法帧返回 -1
     */
    public static int parseFrameType(byte[] frame) {
        if (frame == null || frame.length < 5) return -1;
        if ((frame[0] & 0xFF) != (STX & 0xFF)) return -1;
        int len = (frame[2] & 0xFF) | ((frame[3] & 0xFF) << 8);
        if (frame.length != 5 + len) return -1;
        int cs = 0;
        for (int i = 0; i < 4 + len; i++) cs ^= (frame[i] & 0xFF);
        if ((cs & 0xFF) != (frame[4 + len] & 0xFF)) return -1;
        return frame[1] & 0xFF;
    }

    /** 提取帧 Payload（不拷贝，只定位） */
    public static byte[] getPayload(byte[] frame) {
        int len = (frame[2] & 0xFF) | ((frame[3] & 0xFF) << 8);
        byte[] payload = new byte[len];
        System.arraycopy(frame, 4, payload, 0, len);
        return payload;
    }

    /** 语音指令 ID → 中文名（5.1 节） */
    public static String voiceCmdName(int id) {
        switch (id) {
            case 0x01: return "接听电话";
            case 0x02: return "挂断电话";
            case 0x03: return "打开导航";
            case 0x04: return "关闭导航";
            case 0x05: return "暂停播放";
            case 0x06: return "继续播放";
            case 0x07: return "打开转录";
            case 0x08: return "关闭转录";
            case 0x09: return "打开翻译";
            case 0x0A: return "关闭翻译";
            case 0x0B: return "Hi, Diri (唤醒词)";
            case 0x0C: return "打开通知";
            case 0x0D: return "清除通知";
            case 0x0E: return "打开配送";
            case 0x0F: return "结束配送";
            default: return "未知指令(0x" + Integer.toHexString(id) + ")";
        }
    }

    /** 导航动作 → 中文名 */
    public static String navActionName(int action) {
        switch (action) {
            case NAV_STRAIGHT: return "直行";
            case NAV_LEFT: return "左转";
            case NAV_RIGHT: return "右转";
            case NAV_LEFT_UTURN: return "左掉头";
            case NAV_RIGHT_UTURN: return "右掉头";
            case NAV_SLIGHT_LEFT: return "稍左";
            case NAV_SLIGHT_RIGHT: return "稍右";
            case NAV_ARRIVE: return "到达";
            case NAV_ROUNDABOUT: return "环岛";
            case NAV_REPLAN: return "重新规划";
            case NAV_IDLE: return "空闲";
            default: return "未知(" + action + ")";
        }
    }

    // ===================== 字节工具 =====================
    private static void putU16LE(byte[] buf, int off, int v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static void putU32LE(byte[] buf, int off, long v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >> 8) & 0xFF);
        buf[off + 2] = (byte) ((v >> 16) & 0xFF);
        buf[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    /** 供测试/日志：帧转十六进制字符串 */
    public static String toHexString(byte[] data) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder();
        for (byte b : data) {
            String h = Integer.toHexString(b & 0xFF);
            if (h.length() == 1) sb.append('0');
            sb.append(h).append(' ');
        }
        return sb.toString().trim();
    }
}
