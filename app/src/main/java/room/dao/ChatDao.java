package room.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

import room.ChatMessageEntity;
import room.ChatSessionEntity;

@Dao
public interface ChatDao {

    // ---------- 会话 ----------

    /** 新建会话，返回自增 id */
    @Insert
    long insertSession(ChatSessionEntity session);

    /** 改标题 / 更新时间 */
    @Update
    void updateSession(ChatSessionEntity session);

    /** 全部会话，最近说过话的排前面 */
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC, id DESC")
    List<ChatSessionEntity> getSessions();

    /** 删除会话本身 */
    @Query("DELETE FROM chat_sessions WHERE id = :id")
    void deleteSession(long id);

    // ---------- 消息 ----------

    /** 追加一条消息，返回自增 id */
    @Insert
    long insertMessage(ChatMessageEntity message);

    /** 某个会话的全部消息，按时间正序 */
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY id ASC")
    List<ChatMessageEntity> getMessages(long sessionId);

    /** 清空某个会话的消息，返回删除条数 */
    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    int clearMessages(long sessionId);
}
