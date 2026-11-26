package room;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import room.dao.ChatDao;
import room.dao.TodoDao;
import room.dao.UserDao;

/**
 * Room 数据库：用户信息 + 待办任务 + AI 对话
 * 单例模式，全局共享一个数据库实例
 *
 * v1：users
 * v2：新增 todos（待办任务），用 Migration 保留已有用户数据
 * v3：todos 增加 reminder / repeat（提醒与重复规则），保留全部已有数据
 * v4：todos 增加 nextAt（重复任务的下次触发时间戳）
 * v5：新增 chat_sessions / chat_messages（AI 对话与会话），保留全部已有数据
 * v6：chat_messages 增加 sources（联网搜索来源），保留全部已有数据
 */
@Database(entities = {UserEntity.class, TodoEntity.class,
        ChatSessionEntity.class, ChatMessageEntity.class},
        version = 6, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {

    private static final String DB_NAME = "glassesApp.db";
    private static volatile AppDatabase INSTANCE;

    public abstract UserDao userDao();

    public abstract TodoDao todoDao();

    public abstract ChatDao chatDao();

    /** v1 → v2：只新增 todos 表，不动 users 表数据 */
    private static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `todos` ("
                            + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                            + "`title` TEXT, "
                            + "`time` TEXT, "
                            + "`category` TEXT, "
                            + "`extra` TEXT, "
                            + "`desc` TEXT, "
                            + "`priority` INTEGER NOT NULL DEFAULT 0, "
                            + "`done` INTEGER NOT NULL DEFAULT 0, "
                            + "`doneAt` INTEGER NOT NULL DEFAULT 0, "
                            + "`createdAt` INTEGER NOT NULL DEFAULT 0, "
                            + "`updatedAt` INTEGER NOT NULL DEFAULT 0)");
        }
    };

    /** v2 → v3：todos 补 reminder、repeat 两列，不动任何已有数据 */
    private static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `todos` ADD COLUMN `reminder` TEXT");
            database.execSQL("ALTER TABLE `todos` ADD COLUMN `repeat` TEXT");
        }
    };

    /** v3 → v4：todos 补 nextAt 列，不动已有数据 */
    private static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `todos` ADD COLUMN `nextAt` INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * v4 → v5：新增 AI 对话两张表
     * 只建表，不动 users / todos，已有待办数据原样保留
     */
    private static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_sessions` ("
                            + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                            + "`title` TEXT, "
                            + "`createdAt` INTEGER NOT NULL DEFAULT 0, "
                            + "`updatedAt` INTEGER NOT NULL DEFAULT 0)");
            database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_messages` ("
                            + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                            + "`sessionId` INTEGER NOT NULL DEFAULT 0, "
                            + "`role` TEXT, "
                            + "`content` TEXT, "
                            + "`reasoning` TEXT, "
                            + "`createdAt` INTEGER NOT NULL DEFAULT 0)");
            database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_sessionId` "
                            + "ON `chat_messages` (`sessionId`)");
        }
    };

    /**
     * v5 → v6：chat_messages 补 sources 列（联网来源 JSON）
     * 只加一列，不动 users / todos / 已有对话
     */
    private static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `sources` TEXT");
        }
    };

    public static AppDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    DB_NAME)
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                                    MIGRATION_4_5, MIGRATION_5_6)
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
