package room;

import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * AI 对话消息表
 *
 * role：user 用户提问、assistant 模型回答
 * reasoning：思考模式下的思维链，非思考模式为空
 * sources：联网搜索来源，JSON 数组（[{title,url,site,snippet}]），没联网时为空
 */
@Entity(tableName = "chat_messages", indices = {@Index("sessionId")})
public class ChatMessageEntity {

    @PrimaryKey(autoGenerate = true)
    private long id;

    private long sessionId; // 所属会话 id
    private String role;    // user / assistant
    private String content; // 正文
    private String reasoning; // 思维链，可为空
    private String sources;  // 联网搜索来源（JSON 数组字符串），可为空
    private long createdAt; // 时间戳

    public ChatMessageEntity() {
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getSessionId() {
        return sessionId;
    }

    public void setSessionId(long sessionId) {
        this.sessionId = sessionId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getReasoning() {
        return reasoning;
    }

    public void setReasoning(String reasoning) {
        this.reasoning = reasoning;
    }

    public String getSources() {
        return sources;
    }

    public void setSources(String sources) {
        this.sources = sources;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
