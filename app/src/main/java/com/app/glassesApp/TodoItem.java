package com.app.glassesApp;

import room.TodoEntity;

/**
 * 待办事项数据模型（界面层）
 * 与数据库实体 TodoEntity 一一对应，负责读写转换
 */
public class TodoItem {

    private long id;          // 数据库主键，0 表示尚未入库
    private String title;     // 任务标题
    private String time;      // 时间/日期，如 11:00、11月18日
    private String category;  // 分类/所属项目，如 创作计划、收集箱
    private String extra;     // 右侧附加信息，如 30分钟、标签
    private String desc;      // 描述
    private boolean priority; // 是否高优先级（橙色标签）
    private boolean done;     // 是否已完成
    private long doneAt;      // 完成时间戳
    private long createdAt;   // 创建时间戳
    private String reminder;  // 提醒文案
    private String repeat;    // 重复规则
    private long nextAt;      // 下次重复触发时间戳

    public TodoItem() {
    }

    public TodoItem(String title, String time, String category, String extra,
                    boolean priority, boolean done) {
        this.title = title;
        this.time = time;
        this.category = category;
        this.extra = extra;
        this.priority = priority;
        this.done = done;
    }

    /** 数据库实体 → 界面模型 */
    public static TodoItem from(TodoEntity e) {
        if (e == null) return null;
        TodoItem item = new TodoItem();
        item.id = e.getId();
        item.title = e.getTitle();
        item.time = e.getTime();
        item.category = e.getCategory();
        item.extra = e.getExtra();
        item.desc = e.getDesc();
        item.priority = e.isPriority();
        item.done = e.isDone();
        item.doneAt = e.getDoneAt();
        item.createdAt = e.getCreatedAt();
        item.reminder = e.getReminder();
        item.repeat = e.getRepeat();
        item.nextAt = e.getNextAt();
        return item;
    }

    /** 界面模型 → 数据库实体 */
    public TodoEntity toEntity() {
        TodoEntity e = new TodoEntity();
        e.setId(id);
        e.setTitle(title);
        e.setTime(time);
        e.setCategory(category);
        e.setExtra(extra);
        e.setDesc(desc);
        e.setPriority(priority);
        e.setDone(done);
        e.setDoneAt(doneAt);
        e.setCreatedAt(createdAt);
        e.setReminder(reminder);
        e.setRepeat(repeat);
        e.setNextAt(nextAt);
        e.setUpdatedAt(System.currentTimeMillis());
        return e;
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getTime() { return time; }
    public void setTime(String time) { this.time = time; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getExtra() { return extra; }
    public void setExtra(String extra) { this.extra = extra; }

    public String getDesc() { return desc; }
    public void setDesc(String desc) { this.desc = desc; }

    public boolean isPriority() { return priority; }
    public void setPriority(boolean priority) { this.priority = priority; }

    public boolean isDone() { return done; }
    public void setDone(boolean done) { this.done = done; }

    public long getDoneAt() { return doneAt; }
    public void setDoneAt(long doneAt) { this.doneAt = doneAt; }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    public String getReminder() { return reminder; }
    public void setReminder(String reminder) { this.reminder = reminder; }

    public String getRepeat() { return repeat; }
    public void setRepeat(String repeat) { this.repeat = repeat; }

    public long getNextAt() { return nextAt; }
    public void setNextAt(long nextAt) { this.nextAt = nextAt; }
}
