package room.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

import room.TodoEntity;

@Dao
public interface TodoDao {

    /** 新增任务，返回自增 id */
    @Insert
    long insert(TodoEntity todo);

    /** 更新任务（改标题、时间、项目、优先级等，也用于勾选完成） */
    @Update
    void update(TodoEntity todo);

    /** 删除单条任务（用户手动删除） */
    @Delete
    void delete(TodoEntity todo);

    /** 按 id 删除（用户手动删除） */
    @Query("DELETE FROM todos WHERE id = :id")
    void deleteById(long id);

    /** 全部任务 */
    @Query("SELECT * FROM todos")
    List<TodoEntity> getAll();

    /** 待办中（未完成），按创建时间倒序 */
    @Query("SELECT * FROM todos WHERE done = 0 ORDER BY createdAt DESC")
    List<TodoEntity> getTodos();

    /** 已完成，按完成时间倒序 */
    @Query("SELECT * FROM todos WHERE done = 1 ORDER BY doneAt DESC")
    List<TodoEntity> getDone();

    /** 按 id 查询，用于编辑回填 */
    @Query("SELECT * FROM todos WHERE id = :id LIMIT 1")
    TodoEntity findById(long id);

    /**
     * 自动清理：删除「已完成且完成时间早于 cutoff」的任务
     * cutoff = 当前时间 - 7 天
     */
    @Query("DELETE FROM todos WHERE done = 1 AND doneAt > 0 AND doneAt < :cutoff")
    int deleteDoneBefore(long cutoff);

    /** 任务总数 */
    @Query("SELECT COUNT(*) FROM todos")
    int count();
}
