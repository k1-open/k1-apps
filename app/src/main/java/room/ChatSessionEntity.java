package room;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * AI 对话会话表
 *
 * title 就是左侧抽屉里显示的那一行；新会话建出来叫「新对话」，
 * 用户发出第一条提问后，标题会被改成那条提问（截断版）。
 */
@Entity(tableName = "chat_sessions")
public class ChatSessionEntity {

    @PrimaryKey(autoGenerate = true)
    private long id;

    private String title;   // 会话标题
    private long createdAt; // 创建时间戳
    private long updatedAt; // 最后一条消息的时间戳，列表按它倒序

    public ChatSessionEntity() {
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }
}
