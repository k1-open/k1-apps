package com.app.glassesApp;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * 待办列表适配器（分组头 + 任务条目 双 viewType）
 */
public class TodoAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ITEM = 1;

    private final List<Row> rows = new ArrayList<>();
    private OnItemCheckListener checkListener;
    private OnItemActionListener actionListener;

    public interface OnItemCheckListener {
        void onCheckClick(int position, TodoItem item);
    }

    public interface OnItemActionListener {
        /** 点击条目正文：编辑任务 */
        void onEdit(TodoItem item);

        /** 长按条目：删除任务 */
        void onDelete(TodoItem item);
    }

    public void setCheckListener(OnItemCheckListener listener) {
        this.checkListener = listener;
    }

    public void setActionListener(OnItemActionListener listener) {
        this.actionListener = listener;
    }

    /** 一行：分组头或任务条目 */
    public static class Row {
        public final int type;
        public String headerTitle;
        public String headerMeta;
        public TodoItem item;

        private Row(int type) { this.type = type; }

        public static Row header(String title, String meta) {
            Row r = new Row(TYPE_HEADER);
            r.headerTitle = title;
            r.headerMeta = meta;
            return r;
        }

        public static Row item(TodoItem item) {
            Row r = new Row(TYPE_ITEM);
            r.item = item;
            return r;
        }
    }

    public void submit(List<Row> newRows) {
        rows.clear();
        rows.addAll(newRows);
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(inflater.inflate(R.layout.item_todo_header, parent, false));
        }
        return new ItemHolder(inflater.inflate(R.layout.item_todo, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        if (holder instanceof HeaderHolder) {
            HeaderHolder h = (HeaderHolder) holder;
            h.title.setText(row.headerTitle);
            h.meta.setText(row.headerMeta == null ? "" : row.headerMeta);
            return;
        }
        ItemHolder h = (ItemHolder) holder;
        TodoItem item = row.item;

        h.title.setText(item.getTitle());
        h.time.setText(shortTime(item.getTime()));

        if (item.getCategory() == null || item.getCategory().isEmpty()) {
            h.category.setVisibility(View.GONE);
        } else {
            h.category.setVisibility(View.VISIBLE);
            h.category.setText(item.getCategory());
        }

        if (item.getExtra() == null || item.getExtra().isEmpty()) {
            h.extra.setVisibility(View.GONE);
        } else {
            h.extra.setVisibility(View.VISIBLE);
            h.extra.setText(item.getExtra());
        }

        if (item.isPriority()) {
            h.priority.setVisibility(View.VISIBLE);
        } else {
            h.priority.setVisibility(View.GONE);
        }

        // 完成态样式：实心黄圆 + 白对勾，文字置灰
        if (item.isDone()) {
            h.checkBg.setBackgroundResource(R.drawable.bg_check_circle_done);
            h.checkIcon.setVisibility(View.VISIBLE);
            h.title.setTextColor(0xFF999999);
            h.time.setTextColor(0xFFAAAAAA);
            h.category.setTextColor(0xFFAAAAAA);
            h.extra.setTextColor(0xFFAAAAAA);
        } else {
            h.checkBg.setBackgroundResource(R.drawable.bg_check_circle);
            h.checkIcon.setVisibility(View.GONE);
            h.title.setTextColor(0xFF1A1A1A);
            h.time.setTextColor(0xFF888888);
            h.category.setTextColor(0xFF666666);
            h.extra.setTextColor(0xFF888888);
        }

        // 点圆圈：切换完成态；点正文：编辑；长按：删除
        h.checkBox.setOnClickListener(v -> {
            if (checkListener != null) {
                checkListener.onCheckClick(holder.getBindingAdapterPosition(), item);
            }
        });
        h.itemView.setOnClickListener(v -> {
            if (actionListener != null) {
                actionListener.onEdit(item);
            }
        });
        h.itemView.setOnLongClickListener(v -> {
            if (actionListener != null) {
                actionListener.onDelete(item);
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    /** 列表空间有限，有日期时只显示时分：「11月16日 09:00」→「09:00」 */
    private static String shortTime(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2}:\\d{2})").matcher(raw);
        return m.find() ? m.group(1) : raw;
    }

    static class HeaderHolder extends RecyclerView.ViewHolder {
        TextView title;
        TextView meta;

        HeaderHolder(View v) {
            super(v);
            title = v.findViewById(R.id.tvHeaderTitle);
            meta = v.findViewById(R.id.tvHeaderMeta);
        }
    }

    static class ItemHolder extends RecyclerView.ViewHolder {
        View checkBox;
        View checkBg;
        View checkIcon;
        TextView title;
        TextView priority;
        TextView time;
        TextView category;
        TextView extra;

        ItemHolder(View v) {
            super(v);
            checkBox = v.findViewById(R.id.checkBox);
            checkBg = v.findViewById(R.id.checkBg);
            checkIcon = v.findViewById(R.id.checkIcon);
            title = v.findViewById(R.id.tvTitle);
            priority = v.findViewById(R.id.tvPriority);
            time = v.findViewById(R.id.tvTime);
            category = v.findViewById(R.id.tvCategory);
            extra = v.findViewById(R.id.tvExtra);
        }
    }
}
