package utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import room.AppDatabase;
import room.ChatMessageEntity;
import room.ChatSessionEntity;
import room.TodoEntity;
import room.UserEntity;
import room.dao.ChatDao;
import room.dao.TodoDao;
import room.dao.UserDao;

// 全局数据库工具：项目任意位置一行调用CRUD，内部自动子线程，回调切回主线程更新UI
public class DBHelper {

    // 单例
    private static DBHelper INSTANCE;
    private final UserDao userDao;
    private final TodoDao todoDao;
    private final ChatDao chatDao;
    // 线程池，复用线程，不用反复new Thread
    private final ExecutorService executor;
    // 主线程Handler，用来回调UI
    private final Handler mainHandler;

    private DBHelper(Context context) {
        AppDatabase db = AppDatabase.getInstance(context.getApplicationContext());
        userDao = db.userDao();
        todoDao = db.todoDao();
        chatDao = db.chatDao();
        executor = Executors.newSingleThreadExecutor();
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public static DBHelper getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (DBHelper.class) {
                if (INSTANCE == null) {
                    INSTANCE = new DBHelper(context);
                }
            }
        }
        return INSTANCE;
    }

    // ===================== 用户 CRUD =====================
    // 新增用户
    public void insertUser(UserEntity user, OnResultCallback<Void> callback) {
        executor.execute(() -> {
            try {
                if (!PasswordHasher.isHashed(user.getPassword())) {
                    user.setPassword(PasswordHasher.hash(user.getPassword()));
                }
                userDao.insert(user);
                postCallback(callback, null, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 查询全部用户
    public void getAllUser(OnResultCallback<List<UserEntity>> callback) {
        executor.execute(() -> {
            try {
                List<UserEntity> data = userDao.getAllUsers();
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 登录：用户名 + 密码匹配，查不到返回 null
    public void loginUser(String username, String password, OnResultCallback<UserEntity> callback) {
        executor.execute(() -> {
            try {
                UserEntity user = userDao.findByName(username);
                if (user != null && PasswordHasher.verify(password, user.getPassword())) {
                    if (!PasswordHasher.isHashed(user.getPassword())) {
                        user.setPassword(PasswordHasher.hash(password));
                        userDao.updateUser(user);
                    }
                } else {
                    user = null;
                }
                postCallback(callback, user, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 按用户名查重，注册前用
    public void findUserByName(String username, OnResultCallback<UserEntity> callback) {
        executor.execute(() -> {
            try {
                UserEntity user = userDao.findByName(username);
                postCallback(callback, user, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 更新用户
    public void updateUser(UserEntity user, OnResultCallback<Void> callback) {
        executor.execute(() -> {
            try {
                if (!PasswordHasher.isHashed(user.getPassword())) {
                    user.setPassword(PasswordHasher.hash(user.getPassword()));
                }
                userDao.updateUser(user);
                postCallback(callback, null, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // ===================== 待办 CRUD =====================
    // 新增任务，回调返回自增 id
    public void insertTodo(TodoEntity todo, OnResultCallback<Long> callback) {
        executor.execute(() -> {
            try {
                long id = todoDao.insert(todo);
                postCallback(callback, id, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 更新任务
    public void updateTodo(TodoEntity todo, OnResultCallback<Void> callback) {
        executor.execute(() -> {
            try {
                todo.setUpdatedAt(System.currentTimeMillis());
                todoDao.update(todo);
                postCallback(callback, null, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 删除任务（用户手动删除）
    public void deleteTodo(long id, OnResultCallback<Void> callback) {
        executor.execute(() -> {
            try {
                todoDao.deleteById(id);
                postCallback(callback, null, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 查询待办（未完成）
    public void getTodos(OnResultCallback<List<TodoEntity>> callback) {
        executor.execute(() -> {
            try {
                List<TodoEntity> data = todoDao.getTodos();
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 查询已完成
    public void getDoneTodos(OnResultCallback<List<TodoEntity>> callback) {
        executor.execute(() -> {
            try {
                List<TodoEntity> data = todoDao.getDone();
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 查询全部
    public void getAllTodos(OnResultCallback<List<TodoEntity>> callback) {
        executor.execute(() -> {
            try {
                List<TodoEntity> data = todoDao.getAll();
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 按 id 查询
    public void findTodo(long id, OnResultCallback<TodoEntity> callback) {
        executor.execute(() -> {
            try {
                TodoEntity data = todoDao.findById(id);
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 自动清理：删除完成时间早于 cutoff 的任务，回调返回删除条数
    public void cleanDoneBefore(long cutoff, OnResultCallback<Integer> callback) {
        executor.execute(() -> {
            try {
                int deleted = todoDao.deleteDoneBefore(cutoff);
                postCallback(callback, deleted, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 任务总数
    public void countTodos(OnResultCallback<Integer> callback) {
        executor.execute(() -> {
            try {
                int count = todoDao.count();
                postCallback(callback, count, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // ===================== 重复任务调度 =====================
    /**
     * 到点检查：把「每天 / 每周 / 每月」的任务按周期放回待办
     *
     * - 未完成的任务：只把下次触发时间往后推（它本身就在待办里，不再造副本）
     * - 已完成的任务：复制出一条新的未完成待办，原记录留在已完成里当历史，并把它的调度关掉
     *
     * 同一条重复链上始终只有一条记录带 nextAt，
     * 所以用户手动删掉那条，链就断了 —— 到点也不会再添加。
     */
    public void refreshRepeats(long now, OnResultCallback<Integer> callback) {
        executor.execute(() -> {
            try {
                List<TodoEntity> all = todoDao.getAll();
                int changed = 0;
                for (TodoEntity task : all) {
                    if (task == null || task.getNextAt() <= 0) continue;
                    if (now < task.getNextAt()) continue;

                    String rule = task.getRepeat();
                    if (periodOf(rule) <= 0) {
                        // 规则已经失效（比如被改成不重复），直接关掉调度，避免死循环
                        task.setNextAt(0);
                        todoDao.update(task);
                        changed++;
                        continue;
                    }

                    long next = task.getNextAt();
                    int guard = 0;
                    while (next <= now && guard++ < 5000) {
                        next = nextOccurrence(next, rule);
                    }

                    if (task.isDone()) {
                        todoDao.insert(copyAsNew(task, next, now));
                        task.setNextAt(0);
                        todoDao.update(task);
                    } else {
                        task.setNextAt(next);
                        todoDao.update(task);
                    }
                    changed++;
                }
                postCallback(callback, changed, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    /** 周期（单位：天，仅用于判断规则是否有效；真正的推算走 nextOccurrence） */
    private static int periodOf(String rule) {
        if ("每天".equals(rule)) return 1;
        if ("每周".equals(rule)) return 7;
        if ("每月".equals(rule)) return 30;
        return 0;
    }

    /** 按日历推算下一个触发时刻，避免每月用 30 天近似 */
    private static long nextOccurrence(long base, String rule) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(base);
        if ("每天".equals(rule)) {
            c.add(java.util.Calendar.DAY_OF_YEAR, 1);
        } else if ("每周".equals(rule)) {
            c.add(java.util.Calendar.DAY_OF_YEAR, 7);
        } else if ("每月".equals(rule)) {
            c.add(java.util.Calendar.MONTH, 1);
        } else {
            return 0;
        }
        return c.getTimeInMillis();
    }

    /** 复制一条待办，重置完成态与时间 */
    private static TodoEntity copyAsNew(TodoEntity src, long nextAt, long now) {
        TodoEntity e = new TodoEntity();
        e.setTitle(src.getTitle());
        e.setDesc(src.getDesc());
        e.setTime(src.getTime());
        e.setCategory(src.getCategory());
        e.setExtra(src.getExtra());
        e.setPriority(src.isPriority());
        e.setDone(false);
        e.setDoneAt(0);
        e.setCreatedAt(now);
        e.setUpdatedAt(now);
        e.setReminder(src.getReminder());
        e.setRepeat(src.getRepeat());
        e.setNextAt(nextAt);
        return e;
    }

    // ===================== AI 对话 CRUD =====================
    // 新建会话，回调返回自增 id
    public void insertChatSession(ChatSessionEntity session, OnResultCallback<Long> callback) {
        executor.execute(() -> {
            try {
                long id = chatDao.insertSession(session);
                postCallback(callback, id, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 更新会话（改标题、刷新最后活跃时间）
    public void updateChatSession(ChatSessionEntity session, OnResultCallback<Void> callback) {
        executor.execute(() -> {
            try {
                chatDao.updateSession(session);
                postCallback(callback, null, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 读取全部会话（按最后活跃倒序）
    public void getChatSessions(OnResultCallback<List<ChatSessionEntity>> callback) {
        executor.execute(() -> {
            try {
                List<ChatSessionEntity> data = chatDao.getSessions();
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 删除会话，连带删掉它下面所有消息
    public void deleteChatSession(long sessionId, OnResultCallback<Void> callback) {
        executor.execute(() -> {
            try {
                chatDao.clearMessages(sessionId);
                chatDao.deleteSession(sessionId);
                postCallback(callback, null, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 追加一条消息，回调返回自增 id
    public void insertChatMessage(ChatMessageEntity message, OnResultCallback<Long> callback) {
        executor.execute(() -> {
            try {
                long id = chatDao.insertMessage(message);
                postCallback(callback, id, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 读取某个会话的全部消息（按时间正序）
    public void getChatMessages(long sessionId, OnResultCallback<List<ChatMessageEntity>> callback) {
        executor.execute(() -> {
            try {
                List<ChatMessageEntity> data = chatDao.getMessages(sessionId);
                postCallback(callback, data, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 清空某个会话的消息，回调返回删除条数
    public void clearChatMessages(long sessionId, OnResultCallback<Integer> callback) {
        executor.execute(() -> {
            try {
                int deleted = chatDao.clearMessages(sessionId);
                postCallback(callback, deleted, null);
            } catch (Exception e) {
                postCallback(callback, null, e);
            }
        });
    }

    // 回调接口
    public interface OnResultCallback<T> {
        void onSuccess(T result);

        void onError(Exception e);
    }

    /** 简化回调：结果和异常一起给，方便页面直接写 lambda */
    public interface SimpleResult<T> {
        void onResult(T result, Exception e);
    }

    // ===== 下面是 chat 系列方法的 lambda 版本，转调上面的同一套实现 =====

    public void insertChatSession(ChatSessionEntity session, SimpleResult<Long> callback) {
        insertChatSession(session, wrap(callback));
    }

    public void updateChatSession(ChatSessionEntity session, SimpleResult<Void> callback) {
        updateChatSession(session, wrap(callback));
    }

    public void getChatSessions(SimpleResult<List<ChatSessionEntity>> callback) {
        getChatSessions(wrap(callback));
    }

    public void deleteChatSession(long sessionId, SimpleResult<Void> callback) {
        deleteChatSession(sessionId, wrap(callback));
    }

    public void insertChatMessage(ChatMessageEntity message, SimpleResult<Long> callback) {
        insertChatMessage(message, wrap(callback));
    }

    public void getChatMessages(long sessionId, SimpleResult<List<ChatMessageEntity>> callback) {
        getChatMessages(sessionId, wrap(callback));
    }

    public void clearChatMessages(long sessionId, SimpleResult<Integer> callback) {
        clearChatMessages(sessionId, wrap(callback));
    }

    private <T> OnResultCallback<T> wrap(SimpleResult<T> simple) {
        return new OnResultCallback<T>() {
            @Override
            public void onSuccess(T result) {
                if (simple != null) simple.onResult(result, null);
            }

            @Override
            public void onError(Exception e) {
                if (simple != null) simple.onResult(null, e);
            }
        };
    }
    // 把回调投递到主线程
    private <T> void postCallback(OnResultCallback<T> callback, T result, Exception e) {
        if (callback == null) return;
        mainHandler.post(() -> {
            if (e == null) {
                callback.onSuccess(result);
            } else {
                callback.onError(e);
            }
        });
    }
}
