package com.app.glassesApp;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.LayoutRes;
import androidx.appcompat.app.AppCompatActivity;

import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import room.TodoEntity;
import utils.DBHelper;

/**
 * 新增 / 编辑任务页面
 *
 * 上半：任务标题 + 描述（200 字计数）+ 六项任务安排
 * 下半：任务预览 + 确认按钮
 *
 * 不带 editId 时是新增，保存走 insert；
 * 带 KEY_EDIT_ID 时是编辑，保存走 update（保留原完成态与创建时间）。
 * 数据直接写入 Room。
 */
public class AddTodoActivity extends AppCompatActivity {

    private static final String TAG = "AddTodoActivity";

    public static final String KEY_EDIT_ID = "extra_edit_id";
    public static final String KEY_TITLE = "extra_title";
    public static final String KEY_DESC = "extra_desc";
    public static final String KEY_PROJECT = "extra_project";
    public static final String KEY_PRIORITY = "extra_priority";
    public static final String KEY_TAG = "extra_tag";
    public static final String KEY_DATE = "extra_date";
    public static final String KEY_REMINDER = "extra_reminder";
    public static final String KEY_REPEAT = "extra_repeat";
    public static final String KEY_NEXT_AT = "extra_next_at";

    private static final int MAX_DESC = 200;
    /** TimePicker 的键盘输入模式，系统没公开常量，按 AOSP 取值 */
    private static final int MODE_KEYBOARD_INPUT = 2;

    private EditText etTitle;
    private EditText etDesc;
    private TextView tvCount;
    private TextView tvDateValue;
    private TextView tvTimeValue;
    private TextView tvProjectValue;
    private TextView tvPriorityValue;
    private TextView tvTagValue;
    private TextView tvReminderValue;
    private TextView tvRepeatValue;
    private TextView tvPreviewTitle;
    private TextView tvPreviewMeta;
    private TextView tvPreviewState;

    private String project;
    private boolean highPriority = false;
    private String tag = "";
    private String dateText = "";
    private String reminder = "";
    private String repeat = "";
    /** 自定义提醒时间，null 表示还没选过 */
    private Calendar reminderAt;
    /** 重复任务的下次触发时间戳，0 表示不调度 */
    private long nextAt = 0;

    private long editId = 0;
    private boolean isEdit = false;
    private boolean saving = false;
    private DBHelper db;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_todo_add);
        utils.WindowInsetsUtil.applySystemBars(this, R.id.addTodoRoot);

        db = DBHelper.getInstance(this);
        editId = getIntent().getLongExtra(KEY_EDIT_ID, 0);
        isEdit = editId > 0;

        project = getString(R.string.add_default_project);
        // 标签默认「生活」；编辑已有任务时不强补默认值，按原记录回填
        tag = isEdit ? "" : getString(R.string.add_default_tag);
        reminder = getString(R.string.add_value_no_reminder);
        repeat = getString(R.string.add_value_no_repeat);

        etTitle = findViewById(R.id.etTitle);
        etDesc = findViewById(R.id.etDesc);
        tvCount = findViewById(R.id.tvCount);
        tvDateValue = findViewById(R.id.tvDateValue);
        tvTimeValue = findViewById(R.id.tvTimeValue);
        tvProjectValue = findViewById(R.id.tvProjectValue);
        tvPriorityValue = findViewById(R.id.tvPriorityValue);
        tvTagValue = findViewById(R.id.tvTagValue);
        tvReminderValue = findViewById(R.id.tvReminderValue);
        tvRepeatValue = findViewById(R.id.tvRepeatValue);
        tvPreviewTitle = findViewById(R.id.tvPreviewTitle);
        tvPreviewMeta = findViewById(R.id.tvPreviewMeta);
        tvPreviewState = findViewById(R.id.tvPreviewState);

        findViewById(R.id.btnClose).setOnClickListener(v -> finish());
        findViewById(R.id.rowDate).setOnClickListener(v -> pickDate());
        findViewById(R.id.rowTime).setOnClickListener(v -> pickTime());
        findViewById(R.id.rowProject).setOnClickListener(v -> pickProject());
        findViewById(R.id.rowPriority).setOnClickListener(v -> pickPriority());
        findViewById(R.id.rowTag).setOnClickListener(v -> pickTag());
        findViewById(R.id.rowReminder).setOnClickListener(v -> pickReminder());
        findViewById(R.id.rowRepeat).setOnClickListener(v -> pickRepeat());
        findViewById(R.id.btnConfirm).setOnClickListener(v -> {
            Log.i(TAG, isEdit ? "点击保存修改" : "点击确认添加");
            save();
        });

        etTitle.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                refreshPreview();
            }
        });
        etDesc.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void afterTextChanged(Editable s) {
                tvCount.setText(getString(R.string.add_count, s.length()));
            }
        });

        tvCount.setText(getString(R.string.add_count, 0));

        if (isEdit) {
            applyEditMode();
            prefillFromIntent();
        } else {
            if (!tag.isEmpty()) {
                // 新增模式：标签默认「生活」，直接显示出来
                tvTagValue.setText(tag);
                tvTagValue.setTextColor(0xFF1A1A1A);
            }
            // 新增时日期默认当前时间
            fillDefaultDate();
        }
        refreshPreview();
    }

    /** 新增时把日期默认为当前时间：11月16日 / 18:05 */
    private void fillDefaultDate() {
        Calendar now = Calendar.getInstance();
        setTaskDateTime(now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
                now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
    }

    // ===================== 编辑模式 =====================
    private void applyEditMode() {
        ((TextView) findViewById(R.id.tvPageTitle)).setText(R.string.add_page_title_edit);
        ((TextView) findViewById(R.id.tvPageSubtitle)).setText(R.string.add_page_subtitle_edit);
        ((TextView) findViewById(R.id.tvTopTag)).setText(R.string.add_top_tag_edit);
        ((TextView) findViewById(R.id.tvConfirmText)).setText(R.string.add_confirm_edit);
        ((TextView) findViewById(R.id.tvConfirmSub)).setText(R.string.add_confirm_sub_edit);
        tvPreviewState.setText(R.string.add_preview_pending_edit);
    }

    private void prefillFromIntent() {
        Intent it = getIntent();

        String title = it.getStringExtra(KEY_TITLE);
        if (title != null) {
            etTitle.setText(title);
            etTitle.setSelection(title.length());
        }
        String desc = it.getStringExtra(KEY_DESC);
        if (desc != null && !desc.isEmpty()) {
            etDesc.setText(desc);
            tvCount.setText(getString(R.string.add_count, desc.length()));
        }

        String date = it.getStringExtra(KEY_DATE);
        if (date != null && !date.isEmpty()) {
            dateText = date;
            syncDateRows();
        }

        String proj = it.getStringExtra(KEY_PROJECT);
        if (proj != null && !proj.isEmpty()) {
            project = proj;
            tvProjectValue.setText(project);
        }

        String tagExtra = it.getStringExtra(KEY_TAG);
        if (tagExtra != null && !tagExtra.isEmpty()) {
            tag = tagExtra;
            tvTagValue.setText(tag);
            tvTagValue.setTextColor(0xFF1A1A1A);
        }

        highPriority = it.getBooleanExtra(KEY_PRIORITY, false);
        tvPriorityValue.setText(highPriority
                ? getString(R.string.add_priority_high)
                : getString(R.string.add_priority_normal));
        tvPriorityValue.setTextColor(highPriority ? 0xFFFF6B35 : 0xFF9A9A94);

        String rem = it.getStringExtra(KEY_REMINDER);
        if (rem != null && !rem.isEmpty()) {
            reminder = rem;
            tvReminderValue.setText(reminder);
            tvReminderValue.setTextColor(reminder.equals(getString(R.string.add_value_no_reminder))
                    ? 0xFF9A9A94 : 0xFF1A1A1A);
        }

        String rep = it.getStringExtra(KEY_REPEAT);
        if (rep != null && !rep.isEmpty()) {
            repeat = rep;
            tvRepeatValue.setText(repeatShow());
            tvRepeatValue.setTextColor(repeat.equals(getString(R.string.add_value_no_repeat))
                    ? 0xFF9A9A94 : 0xFF1A1A1A);
        }

        nextAt = it.getLongExtra(KEY_NEXT_AT, 0);
        if (!repeatShow().equals(getString(R.string.add_value_no_repeat))) {
            tvRepeatValue.setText(repeatShow());
        }
    }

    /** 标题/项目/优先级/日期变化后刷新预览 */
    private void refreshPreview() {
        String title = etTitle.getText().toString().trim();
        if (title.isEmpty()) {
            tvPreviewTitle.setText(R.string.add_preview_empty);
            tvPreviewTitle.setTextColor(0xFFC9C9C4);
        } else {
            tvPreviewTitle.setText(title);
            tvPreviewTitle.setTextColor(0xFF1A1A1A);
        }
        String priorityText = highPriority
                ? getString(R.string.add_priority_high)
                : getString(R.string.add_priority_normal);
        String dateShow = dateText.isEmpty() ? getString(R.string.add_no_date) : dateText;
        tvPreviewMeta.setText(project + " · " + priorityText + " · " + dateShow);
    }

    // ===================== 日期 / 时间（两行各管一段）=====================
    private void pickDate() {
        Calendar c = Calendar.getInstance();
        int[] d = parseMonthDay();
        if (d != null) {
            c.set(Calendar.MONTH, d[0] - 1);
            c.set(Calendar.DAY_OF_MONTH, d[1]);
        }
        DatePickerDialog dialog = new DatePickerDialog(this, (view, year, month, day) -> {
            int[] hm = parseHourMinute();
            setTaskDateTime(month + 1, day, hm[0], hm[1]);
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        dialog.show();
    }

    /** 时间行只管时分；日期没设过就按今天算 */
    private void pickTime() {
        int[] hm = parseHourMinute();
        showTimePicker(hm[0], hm[1], (hour, minute) -> {
            int[] d = parseMonthDay();
            if (d == null) {
                Calendar now = Calendar.getInstance();
                setTaskDateTime(now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH), hour, minute);
            } else {
                setTaskDateTime(d[0], d[1], hour, minute);
            }
        });
    }

    /** 系统时间选择器，弹出后直接切到键盘输入，省掉再点一次键盘图标 */
    private void showTimePicker(int hour, int minute, final OnTimePicked onPicked) {
        TimePickerDialog dialog = new TimePickerDialog(this,
                (view, h, m) -> onPicked.onPicked(h, m), hour, minute, true);
        dialog.setOnShowListener(d -> {
            Window window = dialog.getWindow();
            if (window == null) return;
            View root = window.getDecorView();
            TimePicker picker = findTimePicker(root);
            if (picker != null) {
                try {
                    TimePicker.class.getMethod("setCurrentMode", int.class).invoke(picker, MODE_KEYBOARD_INPUT);
                } catch (Throwable e) {
                    // 系统不支持就留在时钟盘，功能本身不受影响
                    Log.w(TAG, "setCurrentMode 不可用: " + e);
                }
            }
            if (isKeyboardShown(root)) return;
            // 反射没生效，就替用户点一下左下角那个键盘图标
            ImageButton toggle = findKeyboardToggle(root);
            if (toggle != null) toggle.post(toggle::performClick);
        });
        dialog.show();
    }

    /** 键盘输入模式下会露出「时」输入框，用它判断当前是哪一态 */
    private boolean isKeyboardShown(View root) {
        int id = getResources().getIdentifier("input_hour", "id", "android");
        if (id == 0) return false;
        View hourInput = root.findViewById(id);
        return hourInput != null && hourInput.getVisibility() == View.VISIBLE
                && hourInput.getHeight() > 0;
    }

    private ImageButton findKeyboardToggle(View root) {
        if (root instanceof ImageButton) return (ImageButton) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                ImageButton found = findKeyboardToggle(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private TimePicker findTimePicker(View root) {
        if (root instanceof TimePicker) return (TimePicker) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                TimePicker found = findTimePicker(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** 日期 + 时分统一落到 dateText，两行各自刷新 */
    private void setTaskDateTime(int month, int day, int hour, int minute) {
        int h = Math.max(0, Math.min(23, hour));
        int m = Math.max(0, Math.min(59, minute));
        dateText = String.format(Locale.CHINA, "%d月%d日 %02d:%02d", month, day, h, m);
        syncDateRows();
        // 日期或时间变了，重复的触发时刻跟着重算
        if (nextAt > 0) {
            nextAt = computeNextAt(repeat);
            tvRepeatValue.setText(repeatShow());
        }
        refreshPreview();
    }

    /** 日期行只显示日期，时间行只显示时分 */
    private void syncDateRows() {
        int[] d = parseMonthDay();
        if (d == null) {
            tvDateValue.setText(R.string.add_value_unset_date);
            tvDateValue.setTextColor(0xFF9A9A94);
        } else {
            tvDateValue.setText(String.format(Locale.CHINA, "%d月%d日", d[0], d[1]));
            tvDateValue.setTextColor(0xFF1A1A1A);
        }
        if (hasTimePart(dateText)) {
            int[] hm = parseHourMinute();
            tvTimeValue.setText(String.format(Locale.CHINA, "%02d:%02d", hm[0], hm[1]));
            tvTimeValue.setTextColor(0xFF1A1A1A);
        } else {
            tvTimeValue.setText(R.string.add_value_unset_time);
            tvTimeValue.setTextColor(0xFF9A9A94);
        }
    }

    /** 从文案里取「月」「日」，没设日期返回 null */
    private int[] parseMonthDay() {
        String src = dateText == null ? "" : dateText;
        Matcher matcher = Pattern.compile("(\\d{1,2})月(\\d{1,2})日").matcher(src);
        if (!matcher.find()) return null;
        return new int[]{Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))};
    }

    /** 文案里是否已经带了时分 */
    private boolean hasTimePart(String text) {
        return text != null && Pattern.compile("(\\d{1,2}):(\\d{2})").matcher(text).find();
    }

    // ===================== 所属项目（手动输入） =====================
    private void pickProject() {
        showInputSheet(R.string.add_row_project, R.drawable.ic_folder, 0xFF3E7BFA, project, value -> {
            // 手动清空时回落到默认项目，避免出现空项目
            project = value.isEmpty() ? getString(R.string.add_default_project) : value;
            tvProjectValue.setText(project);
            refreshPreview();
        });
    }

    // ===================== 优先级 =====================
    private void pickPriority() {
        String[] items = {getString(R.string.add_priority_normal), getString(R.string.add_priority_high)};
        showOptionSheet(R.string.add_row_priority, R.drawable.ic_flag, 0xFFFF6B35,
                items, highPriority ? 1 : 0, 1, index -> {
                    highPriority = index == 1;
                    tvPriorityValue.setText(items[index]);
                    tvPriorityValue.setTextColor(highPriority ? 0xFFFF6B35 : 0xFF9A9A94);
                    refreshPreview();
                });
    }

    // ===================== 标签（手动输入） =====================
    private void pickTag() {
        showInputSheet(R.string.add_row_tag, R.drawable.ic_tag, 0xFF2FA8A0, tag, value -> {
            tag = value;
            tvTagValue.setText(tag.isEmpty() ? getString(R.string.add_value_no_tag) : tag);
            tvTagValue.setTextColor(tag.isEmpty() ? 0xFF9A9A94 : 0xFF1A1A1A);
        });
    }

    // ===================== 提醒 =====================
    private void pickReminder() {
        String[] items = {getString(R.string.add_value_no_reminder), "10分钟后", "1小时后", "明天 9:00",
                getString(R.string.add_value_custom_time)};
        showOptionSheet(R.string.add_row_reminder, R.drawable.ic_bell, 0xFFE0A21C,
                items, indexOf(items, reminder), -1, index -> {
                    // 最后一项是「自定义时间」，交给日期 + 时间选择器
                    if (index == items.length - 1) {
                        pickCustomReminderTime();
                        return;
                    }
                    reminder = items[index];
                    reminderAt = null;
                    tvReminderValue.setText(reminder);
                    tvReminderValue.setTextColor(index == 0 ? 0xFF9A9A94 : 0xFF1A1A1A);
                });
    }

    /** 自定义提醒：先选日期，再选时分；面板收起后再弹，避免窗口叠层 */
    private void pickCustomReminderTime() {
        etTitle.postDelayed(this::pickReminderDate, 180);
    }

    private void pickReminderDate() {
        Calendar base = reminderAt != null ? (Calendar) reminderAt.clone() : Calendar.getInstance();
        if (reminderAt == null) base.add(Calendar.HOUR_OF_DAY, 1);
        DatePickerDialog date = new DatePickerDialog(this, (view, year, month, day) -> {
            pickReminderClock(year, month, day, base);
        }, base.get(Calendar.YEAR), base.get(Calendar.MONTH), base.get(Calendar.DAY_OF_MONTH));
        date.show();
    }

    private void pickReminderClock(int year, int month, int day, Calendar base) {
        TimePickerDialog time = new TimePickerDialog(this, (view, hour, minute) -> {
            Calendar at = Calendar.getInstance();
            at.set(year, month, day, hour, minute, 0);
            at.set(Calendar.MILLISECOND, 0);
            reminderAt = at;
            reminder = formatReminderTime(at);
            tvReminderValue.setText(reminder);
            tvReminderValue.setTextColor(0xFF1A1A1A);
        }, base.get(Calendar.HOUR_OF_DAY), base.get(Calendar.MINUTE), true);
        time.show();
    }

    /** 今天 08:30 / 明天 08:30 / 11月24日 08:30 */
    private String formatReminderTime(Calendar at) {
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        Calendar target = (Calendar) at.clone();
        target.set(Calendar.HOUR_OF_DAY, 0);
        target.set(Calendar.MINUTE, 0);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        long dayDiff = (target.getTimeInMillis() - today.getTimeInMillis()) / (24L * 60 * 60 * 1000);
        String day;
        if (dayDiff == 0) {
            day = getString(R.string.add_reminder_today);
        } else if (dayDiff == 1) {
            day = getString(R.string.add_reminder_tomorrow);
        } else {
            day = String.format(Locale.CHINA, "%d月%d日",
                    at.get(Calendar.MONTH) + 1, at.get(Calendar.DAY_OF_MONTH));
        }
        return day + " " + String.format(Locale.CHINA, "%02d:%02d",
                at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE));
    }

    // ===================== 重复 =====================
    private void pickRepeat() {
        String[] items = {"不重复", "每天", "每周", "每月"};
        showOptionSheet(R.string.add_row_repeat, R.drawable.ic_repeat, 0xFF3E7BFA,
                items, indexOf(items, repeat), -1, index -> {
                    repeat = items[index];
                    // 设为重复时，按任务自身的时分算出下一次触发时刻；改回不重复就关掉调度
                    nextAt = (index == 0) ? 0 : computeNextAt(repeat);
                    tvRepeatValue.setText(repeatShow());
                    tvRepeatValue.setTextColor(index == 0 ? 0xFF9A9A94 : 0xFF1A1A1A);
                });
    }

    /**
     * 下一次触发时刻：以任务自身的时分（如 11:00；取不到就用 09:00）作为触发点，
     * 从今天算起，已经过了就顺延一个周期。
     */
    private long computeNextAt(String rule) {
        int[] hm = parseHourMinute();
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, hm[0]);
        c.set(Calendar.MINUTE, hm[1]);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long now = System.currentTimeMillis();
        int guard = 0;
        while (c.getTimeInMillis() <= now && guard++ < 5000) {
            if ("每天".equals(rule)) {
                c.add(Calendar.DAY_OF_YEAR, 1);
            } else if ("每周".equals(rule)) {
                c.add(Calendar.DAY_OF_YEAR, 7);
            } else if ("每月".equals(rule)) {
                c.add(Calendar.MONTH, 1);
            } else {
                return 0;
            }
        }
        return c.getTimeInMillis();
    }

    /** 从日期/时间文案里取「时:分」，取不到返回 09:00 */
    private int[] parseHourMinute() {
        String src = dateText == null ? "" : dateText;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2}):(\\d{2})").matcher(src);
        if (m.find()) {
            int hour = Integer.parseInt(m.group(1));
            int minute = Integer.parseInt(m.group(2));
            if (hour >= 0 && hour < 24 && minute >= 0 && minute < 60) {
                return new int[]{hour, minute};
            }
        }
        return new int[]{9, 0};
    }

    private int[] hourMinuteOf(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return new int[]{c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)};
    }

    /** 重复行的显示文案：不重复 / 每天 11:00 */
    private String repeatShow() {
        String noRepeat = getString(R.string.add_value_no_repeat);
        if (repeat == null || repeat.isEmpty() || noRepeat.equals(repeat)) {
            return noRepeat;
        }
        int[] hm = nextAt > 0 ? hourMinuteOf(nextAt) : parseHourMinute();
        return repeat + " " + String.format(Locale.CHINA, "%02d:%02d", hm[0], hm[1]);
    }

    // ===================== 待办风格底部面板 =====================
    /** 统一的底部浮层：白卡 + 深色标题 + 黄色按钮，与待办页卡片同风格 */
    private Dialog buildSheet(@LayoutRes int layoutRes) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(layoutRes);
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
        return dialog;
    }

    /** 单选面板：标题带图标，选中项浅黄药丸 + 对勾 */
    private void showOptionSheet(int titleRes, int iconRes, int iconTint,
                                 String[] items, int checkedIndex, int accentIndex,
                                 OnOptionPicked onPicked) {
        Dialog dialog = buildSheet(R.layout.dialog_todo_options);

        TextView title = dialog.findViewById(R.id.tvSheetTitle);
        ImageView icon = dialog.findViewById(R.id.ivSheetIcon);
        LinearLayout box = dialog.findViewById(R.id.llSheetOptions);

        title.setText(titleRes);
        icon.setImageResource(iconRes);
        if (iconTint != 0) icon.setColorFilter(iconTint);

        for (int i = 0; i < items.length; i++) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_todo_option, box, false);
            TextView option = row.findViewById(R.id.tvOption);
            ImageView check = row.findViewById(R.id.ivOptionCheck);
            option.setText(items[i]);
            if (i == accentIndex) {
                option.setTextColor(0xFFFF6B35);
            }
            if (i == checkedIndex) {
                row.setBackgroundResource(R.drawable.bg_todo_option_selected);
                option.setTypeface(option.getTypeface(), Typeface.BOLD);
                if (i != accentIndex) option.setTextColor(0xFF1A1A1A);
                check.setVisibility(View.VISIBLE);
            }
            final int index = i;
            row.setOnClickListener(v -> {
                onPicked.onPicked(index);
                dialog.dismiss();
            });
            box.addView(row);
        }

        dialog.findViewById(R.id.tvSheetCancel).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    /** 输入面板：圆角输入框 + 取消 / 黄色确定 */
    private void showInputSheet(int titleRes, int iconRes, int iconTint,
                                String current, OnInputDone onDone) {
        Dialog dialog = buildSheet(R.layout.dialog_todo_input);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        ((TextView) dialog.findViewById(R.id.tvSheetTitle)).setText(titleRes);
        ImageView icon = dialog.findViewById(R.id.ivSheetIcon);
        icon.setImageResource(iconRes);
        if (iconTint != 0) icon.setColorFilter(iconTint);

        EditText input = dialog.findViewById(R.id.etSheetInput);
        input.setText(current);
        input.setSelection(input.getText().length());
        input.requestFocus();

        dialog.findViewById(R.id.tvSheetCancel).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.btnSheetOk).setOnClickListener(v -> {
            onDone.onDone(input.getText().toString().trim());
            dialog.dismiss();
        });

        dialog.show();
    }

    private interface OnOptionPicked {
        void onPicked(int index);
    }

    private interface OnInputDone {
        void onDone(String value);
    }

    private interface OnTimePicked {
        void onPicked(int hour, int minute);
    }

    // ===================== 保存到 Room =====================
    private void save() {
        if (saving) return;
        String title = etTitle.getText().toString().trim();
        String desc = etDesc.getText().toString().trim();
        Log.i(TAG, "save title=[" + title + "] project=" + project
                + " high=" + highPriority + " date=[" + dateText + "] tag=[" + tag + "] editId=" + editId);
        if (title.isEmpty()) {
            Toast.makeText(this, R.string.add_need_title, Toast.LENGTH_SHORT).show();
            etTitle.requestFocus();
            return;
        }

        saving = true;
        if (isEdit) {
            updateExisting(title, desc);
        } else {
            insertNew(title, desc);
        }
    }

    /** 新增：插入一条全新任务 */
    private void insertNew(String title, String desc) {
        long now = System.currentTimeMillis();
        TodoEntity e = new TodoEntity();
        e.setTitle(title);
        e.setDesc(desc);
        e.setTime(dateText);
        e.setCategory(project);
        e.setExtra(tag);
        e.setPriority(highPriority);
        e.setReminder(reminder);
        e.setRepeat(repeat);
        e.setNextAt(nextAt);
        e.setDone(false);
        e.setDoneAt(0);
        e.setCreatedAt(now);
        e.setUpdatedAt(now);

        db.insertTodo(e, new DBHelper.OnResultCallback<Long>() {
            @Override
            public void onSuccess(Long id) {
                Log.i(TAG, "新增成功 id=" + id);
                finishWithOk();
            }

            @Override
            public void onError(Exception ex) {
                saving = false;
                Log.e(TAG, "新增失败", ex);
                Toast.makeText(AddTodoActivity.this,
                        getString(R.string.add_save_failed, ex.getMessage()), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** 编辑：取回原记录再改字段，保留完成态、完成时间与创建时间 */
    private void updateExisting(String title, String desc) {
        db.findTodo(editId, new DBHelper.OnResultCallback<TodoEntity>() {
            @Override
            public void onSuccess(TodoEntity origin) {
                if (origin == null) {
                    saving = false;
                    Toast.makeText(AddTodoActivity.this, "任务已不存在", Toast.LENGTH_SHORT).show();
                    return;
                }
                // 保险：已完成任务只允许查看，任何修改都在这里拦下
                if (origin.isDone()) {
                    saving = false;
                    Toast.makeText(AddTodoActivity.this,
                            R.string.detail_readonly_toast, Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                origin.setTitle(title);
                origin.setDesc(desc);
                origin.setTime(dateText);
                origin.setCategory(project);
                origin.setExtra(tag);
                origin.setPriority(highPriority);
                origin.setReminder(reminder);
                origin.setRepeat(repeat);
                origin.setNextAt(nextAt);
                db.updateTodo(origin, new DBHelper.OnResultCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {
                        Log.i(TAG, "更新成功 id=" + editId);
                        finishWithOk();
                    }

                    @Override
                    public void onError(Exception ex) {
                        saving = false;
                        Log.e(TAG, "更新失败", ex);
                        Toast.makeText(AddTodoActivity.this,
                                getString(R.string.add_save_failed, ex.getMessage()), Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onError(Exception ex) {
                saving = false;
                Toast.makeText(AddTodoActivity.this,
                        getString(R.string.add_save_failed, ex.getMessage()), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void finishWithOk() {
        setResult(Activity.RESULT_OK);
        finish();
    }

    /** 在固定选项里找下标；找不到（例如自定义提醒时间）返回 -1，表示没有选中项 */
    private static int indexOf(String[] items, String value) {
        for (int i = 0; i < items.length; i++) {
            if (items[i].equals(value)) return i;
        }
        return -1;
    }

    /** 只关心 afterTextChanged 的轻量 TextWatcher */
    private abstract static class SimpleWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }
}
