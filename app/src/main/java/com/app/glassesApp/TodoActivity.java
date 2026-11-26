package com.app.glassesApp;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import room.TodoEntity;
import utils.DBHelper;

/**
 * 待办界面
 *
 * 数据全部来自 Room（todos 表）：
 * - 勾选圆圈 → 标记完成 / 取消完成（写库，记录完成时间）
 * - 点击正文 → 待办进编辑页；已完成只弹只读详情，不能改
 * - 长按 → 删除任务
 * - 已完成任务：完成后超过 7 天自动删除，也可手动删除
 */
public class TodoActivity extends AppCompatActivity {

    private static final int MODE_ALL = 0;
    private static final int MODE_TODO = 1;
    private static final int MODE_DONE = 2;

    /** 已完成自动清理周期：7 天 */
    private static final long AUTO_DELETE_DONE_MS = 7L * 24 * 60 * 60 * 1000;

    private static final String PREF_TODO = "todo_prefs";
    private static final String KEY_SEEDED = "seeded";

    private final List<TodoItem> todoItems = new ArrayList<>();
    private final List<TodoItem> doneItems = new ArrayList<>();
    private TodoAdapter adapter;
    private int mode = MODE_ALL;
    private DBHelper db;

    private TextView tabAll; //全部
    private TextView tabTodo; //待办
    private TextView tabDone; //已完成
    private TextView Progress; //已完成数（今日进度大数字）
    private TextView ProgressTotal; //进度总数 "/ 6"
    private TextView tvRemain; //还剩 N 件事
    private TextView tvDate; //顶部日期

    /** 新增/编辑任务页返回后，重新从数据库加载 */
    private final ActivityResultLauncher<Intent> addLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK) return;
                mode = MODE_ALL;
                loadFromDb();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_todo);
        utils.WindowInsetsUtil.applySystemBars(this, R.id.todoRoot);

        db = DBHelper.getInstance(this);

        tabAll = findViewById(R.id.tabAll);
        tabTodo = findViewById(R.id.tabTodo);
        tabDone = findViewById(R.id.tabDone);
        Progress = findViewById(R.id.Progress);
        ProgressTotal = findViewById(R.id.ProgressTotal);
        tvRemain = findViewById(R.id.tvRemain);
        tvDate = findViewById(R.id.tvDate);
        RecyclerView rv = findViewById(R.id.rvTodo);

        bindDate();

        adapter = new TodoAdapter();
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setAdapter(adapter);
        // 点圆圈：完成 / 取消完成
        adapter.setCheckListener((position, item) -> toggleDone(item));
        // 点正文：待办进编辑页，已完成只弹只读详情；长按删除
        adapter.setActionListener(new TodoAdapter.OnItemActionListener() {
            @Override
            public void onEdit(TodoItem item) {
                if (item.isDone()) {
                    showDetail(item);
                } else {
                    openEditor(item);
                }
            }

            @Override
            public void onDelete(TodoItem item) {
                confirmDelete(item);
            }
        });

        tabAll.setOnClickListener(v -> switchMode(MODE_ALL));
        tabTodo.setOnClickListener(v -> switchMode(MODE_TODO));
        tabDone.setOnClickListener(v -> switchMode(MODE_DONE));

        // 顶部铅笔图标 → 快捷新增任务
        findViewById(R.id.add_todo).setOnClickListener(v ->
                addLauncher.launch(new Intent(this, AddTodoActivity.class)));

        // 首次进入先写入示例任务，再清理超期已完成，最后加载
        seedIfFirstRunThenLoad();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 每次回到页面都顺带清理一次超过 7 天的已完成
        autoCleanDone();
        // 重复任务到点：该回到待办的放回来
        ensureRepeats();
    }

    /** 每天 / 每周 / 每月的任务，到点后重新出现在待办里 */
    private void ensureRepeats() {
        db.refreshRepeats(System.currentTimeMillis(), new DBHelper.OnResultCallback<Integer>() {
            @Override
            public void onSuccess(Integer changed) {
                if (isFinishing() || isDestroyed()) return;
                if (changed != null && changed > 0) {
                    loadFromDb();
                }
            }

            @Override
            public void onError(Exception e) {
            }
        });
    }

    // ===================== 首次示例数据 =====================
    private void seedIfFirstRunThenLoad() {
        SharedPreferences sp = getSharedPreferences(PREF_TODO, MODE_PRIVATE);
        if (sp.getBoolean(KEY_SEEDED, false)) {
            cleanThenLoad();
            return;
        }
        long now = System.currentTimeMillis();
        String[] titles = {"整理秋季作品集", "采购一周食材", "阅读设计随笔", "晚间拉伸", "晨间散步", "整理书桌"};
        String[] times = {"11:00", "16:30", "20:00", "21:00", "07:30", "09:00"};
        String[] categories = {"创作计划", "日常生活", "自我成长", "日常生活", "日常生活", "自我成长"};
        String[] extras = {"", "", "30分钟", "每天", "", ""};
        boolean[] priorities = {true, false, true, false, false, false};
        boolean[] dones = {false, false, false, false, true, true};

        for (int i = 0; i < titles.length; i++) {
            TodoEntity e = new TodoEntity();
            e.setTitle(titles[i]);
            e.setTime(times[i]);
            e.setCategory(categories[i]);
            e.setExtra(extras[i]);
            e.setDesc("");
            e.setPriority(priorities[i]);
            e.setDone(dones[i]);
            e.setCreatedAt(now + i);
            e.setUpdatedAt(now);
            e.setDoneAt(dones[i] ? now : 0);
            db.insertTodo(e, null);
        }
        sp.edit().putBoolean(KEY_SEEDED, true).apply();
        // 写入是排队执行的，此处稍后加载即可取到
        cleanThenLoad();
    }

    // ===================== 一周自动清理 =====================
    private void autoCleanDone() {
        long cutoff = System.currentTimeMillis() - AUTO_DELETE_DONE_MS;
        db.cleanDoneBefore(cutoff, new DBHelper.OnResultCallback<Integer>() {
            @Override
            public void onSuccess(Integer deleted) {
                if (isFinishing() || isDestroyed()) return;
                if (deleted != null && deleted > 0) {
                    Toast.makeText(TodoActivity.this,
                            "已自动清理 " + deleted + " 条过期已完成任务", Toast.LENGTH_SHORT).show();
                    loadFromDb();
                }
            }

            @Override
            public void onError(Exception e) {
            }
        });
    }

    private void cleanThenLoad() {
        long cutoff = System.currentTimeMillis() - AUTO_DELETE_DONE_MS;
        db.cleanDoneBefore(cutoff, new DBHelper.OnResultCallback<Integer>() {
            @Override
            public void onSuccess(Integer deleted) {
                loadFromDb();
            }

            @Override
            public void onError(Exception e) {
                loadFromDb();
            }
        });
    }

    // ===================== 读库 =====================
    private void loadFromDb() {
        db.getAllTodos(new DBHelper.OnResultCallback<List<TodoEntity>>() {
            @Override
            public void onSuccess(List<TodoEntity> result) {
                if (isFinishing() || isDestroyed()) return;
                bindData(result);
            }

            @Override
            public void onError(Exception e) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TodoActivity.this, "读取待办失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** 数据库结果 → 界面渲染 */
    private void bindData(List<TodoEntity> entities) {
        todoItems.clear();
        doneItems.clear();
        if (entities != null) {
            for (TodoEntity e : entities) {
                TodoItem item = TodoItem.from(e);
                if (item == null) continue;
                if (item.isDone()) {
                    doneItems.add(item);
                } else {
                    todoItems.add(item);
                }
            }
        }
        refresh();
    }

    // ===================== 写库 =====================
    /** 勾选/取消勾选：完成时记录完成时间，取消时清零 */
    private void toggleDone(TodoItem item) {
        boolean target = !item.isDone();
        TodoEntity e = item.toEntity();
        e.setDone(target);
        e.setDoneAt(target ? System.currentTimeMillis() : 0);
        db.updateTodo(e, new DBHelper.OnResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                loadFromDb();
            }

            @Override
            public void onError(Exception e) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TodoActivity.this, "更新失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void confirmDelete(TodoItem item) {
        String tip = item.isDone() ? "删除这条已完成任务？" : "删除这条待办任务？";
        new AlertDialog.Builder(this)
                .setTitle(tip)
                .setMessage(item.getTitle())
                .setPositiveButton("删除", (d, w) -> deleteItem(item))
                .setNegativeButton("取消", null)
                .show();
    }

    private void deleteItem(TodoItem item) {
        db.deleteTodo(item.getId(), new DBHelper.OnResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                Toast.makeText(TodoActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                loadFromDb();
            }

            @Override
            public void onError(Exception e) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(TodoActivity.this, "删除失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** 已完成任务：只读详情面板，不提供任何编辑入口 */
    private void showDetail(TodoItem item) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_todo_detail);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.35f;
            window.setAttributes(lp);
        }

        ((TextView) dialog.findViewById(R.id.tvDetailTitle)).setText(item.getTitle());

        TextView desc = dialog.findViewById(R.id.tvDetailDesc);
        if (item.getDesc() == null || item.getDesc().trim().isEmpty()) {
            desc.setVisibility(View.GONE);
        } else {
            desc.setText(item.getDesc());
        }

        setDetailValue(dialog, R.id.tvDetailProject, item.getCategory());
        setDetailValue(dialog, R.id.tvDetailPriority, item.isPriority()
                ? getString(R.string.add_priority_high)
                : getString(R.string.add_priority_normal));
        setDetailValue(dialog, R.id.tvDetailTag, item.getExtra());
        setDetailValue(dialog, R.id.tvDetailDate, item.getTime());
        setDetailValue(dialog, R.id.tvDetailReminder, item.getReminder());
        setDetailValue(dialog, R.id.tvDetailRepeat, item.getRepeat());

        ((TextView) dialog.findViewById(R.id.tvDetailDoneAt))
                .setText(getString(R.string.detail_done_at, formatStamp(item.getDoneAt())));

        dialog.findViewById(R.id.btnDetailClose).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    /** 空值统一显示成「—」 */
    private void setDetailValue(Dialog dialog, int viewId, String value) {
        TextView tv = dialog.findViewById(viewId);
        tv.setText(value == null || value.trim().isEmpty()
                ? getString(R.string.detail_none) : value);
    }

    /** 时间戳 → 11月16日 15:56；0 表示无记录 */
    private String formatStamp(long millis) {
        if (millis <= 0) return getString(R.string.detail_none);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return String.format(Locale.CHINA, "%d月%d日 %02d:%02d",
                c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** 打开编辑页，带入现有任务内容 */
    private void openEditor(TodoItem item) {        Intent intent = new Intent(this, AddTodoActivity.class);
        intent.putExtra(AddTodoActivity.KEY_EDIT_ID, item.getId());
        intent.putExtra(AddTodoActivity.KEY_TITLE, item.getTitle());
        intent.putExtra(AddTodoActivity.KEY_DESC, item.getDesc());
        intent.putExtra(AddTodoActivity.KEY_DATE, item.getTime());
        intent.putExtra(AddTodoActivity.KEY_PROJECT, item.getCategory());
        intent.putExtra(AddTodoActivity.KEY_TAG, item.getExtra());
        intent.putExtra(AddTodoActivity.KEY_PRIORITY, item.isPriority());
        intent.putExtra(AddTodoActivity.KEY_REMINDER, item.getReminder());
        intent.putExtra(AddTodoActivity.KEY_REPEAT, item.getRepeat());
        intent.putExtra(AddTodoActivity.KEY_NEXT_AT, item.getNextAt());
        addLauncher.launch(intent);
    }

    /** 顶部日期显示当天日期，如「2026年11月16日 周一」 */
    private void bindDate() {
        Calendar c = Calendar.getInstance();
        String[] week = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        String text = String.format(Locale.CHINA, "%d年%d月%d日 %s",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH),
                week[c.get(Calendar.DAY_OF_WEEK) - 1]);
        tvDate.setText(text);
    }

    private void switchMode(int newMode) {
        mode = newMode;
        refresh();
    }

    private void refresh() {
        List<TodoAdapter.Row> rows = new ArrayList<>();
        if (mode == MODE_ALL || mode == MODE_TODO) {
            rows.add(TodoAdapter.Row.header(getString(R.string.todo_next), todoItems.size() + " 项任务"));
            for (TodoItem item : todoItems) {
                rows.add(TodoAdapter.Row.item(item));
            }
        }
        if (mode == MODE_ALL || mode == MODE_DONE) {
            rows.add(TodoAdapter.Row.header(getString(R.string.todo_done_group) + " " + doneItems.size(),
                    getString(R.string.todo_collapse)));
            for (TodoItem item : doneItems) {
                rows.add(TodoAdapter.Row.item(item));
            }
        }
        adapter.submit(rows);

        int total = todoItems.size() + doneItems.size();
        // Tab 计数与选中态
        tabAll.setText(getString(R.string.todo_tab_all) + " " + total);
        tabTodo.setText(getString(R.string.todo_tab_todo) + " " + todoItems.size());
        tabDone.setText(getString(R.string.todo_tab_done) + " " + doneItems.size());
        // 注意：TextView.setText(int) 会被当作资源 ID，数字必须转成字符串
        Progress.setText(String.valueOf(doneItems.size()));
        ProgressTotal.setText("/ " + total);
        tvRemain.setText(getString(R.string.todo_remain, todoItems.size()));
        applyTabStyle(tabAll, mode == MODE_ALL);
        applyTabStyle(tabTodo, mode == MODE_TODO);
        applyTabStyle(tabDone, mode == MODE_DONE);
    }

    private void applyTabStyle(TextView tab, boolean selected) {
        if (selected) {
            tab.setBackgroundResource(R.drawable.bg_tab_selected);
            tab.setTextColor(0xFF1A1A1A);
            tab.setTypeface(tab.getTypeface(), android.graphics.Typeface.BOLD);
        } else {
            tab.setBackgroundResource(0);
            tab.setTextColor(0xFF888888);
            tab.setTypeface(tab.getTypeface(), android.graphics.Typeface.NORMAL);
        }
    }
}
