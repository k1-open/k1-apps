package room;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * 待办任务表
 *
 * done = 0 表示待办中，done = 1 表示已完成
 * doneAt 记录完成时间戳（毫秒），未完成时为 0；用于「完成超过一周自动删除」
 */
@Entity(tableName = "todos")
public class TodoEntity {

    @PrimaryKey(autoGenerate = true)
    private long id;

    private String title;    // 任务标题
    private String time;     // 时间/日期文案，如 11:00、11月18日
    private String category; // 所属项目/分类，如 收集箱、日常生活
    private String extra;    // 附加信息，如 30分钟、标签
    private String desc;     // 描述

    private boolean priority; // 是否高优先级
    private boolean done;     // 是否已完成

    private String reminder;  // 提醒文案，如 不提醒、10分钟后、今天 08:30
    private String repeat;    // 重复规则，如 不重复、每天、每周、每月
    private long nextAt;      // 下次重复触发时间戳，0 表示不参与调度

    private long doneAt;   // 完成时间戳，0 表示未完成
    private long createdAt;// 创建时间戳
    private long updatedAt;// 最后修改时间戳

    public TodoEntity() {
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

    public String getTime() {
        return time;
    }

    public void setTime(String time) {
        this.time = time;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getExtra() {
        return extra;
    }

    public void setExtra(String extra) {
        this.extra = extra;
    }

    public String getDesc() {
        return desc;
    }

    public void setDesc(String desc) {
        this.desc = desc;
    }

    public boolean isPriority() {
        return priority;
    }

    public void setPriority(boolean priority) {
        this.priority = priority;
    }

    public boolean isDone() {
        return done;
    }

    public void setDone(boolean done) {
        this.done = done;
    }

    public String getReminder() {
        return reminder;
    }

    public void setReminder(String reminder) {
        this.reminder = reminder;
    }

    public String getRepeat() {
        return repeat;
    }

    public void setRepeat(String repeat) {
        this.repeat = repeat;
    }

    public long getNextAt() {
        return nextAt;
    }

    public void setNextAt(long nextAt) {
        this.nextAt = nextAt;
    }

    public long getDoneAt() {
        return doneAt;
    }

    public void setDoneAt(long doneAt) {
        this.doneAt = doneAt;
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
