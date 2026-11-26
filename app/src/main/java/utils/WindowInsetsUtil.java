package utils;

import android.app.Activity;
import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * 状态栏/导航栏避让
 *
 * 所有页面都调了 EdgeToEdge.enable()，在 Android 15（targetSdk 35）上系统强制全面屏，
 * 不处理 insets 的页面顶部会被状态栏压住。这里统一给根布局补 padding。
 *
 * 注意：AI 助手页和登录页已各自处理过，不要再对它们调用。
 */
public final class WindowInsetsUtil {

    private WindowInsetsUtil() { }

    /** @param rootId 根布局的 id；传 0 则用 android.R.id.content */
    public static void applySystemBars(Activity activity, int rootId) {
        // Android 14 及以下系统不强制全面屏，页面现有的边距已经够用；
        // 这里只在 Android 15+（targetSdk 35 被强制 edge-to-edge）补 padding，避免多出一截空白。
        if (android.os.Build.VERSION.SDK_INT < 35) return;

        View root = rootId == 0
                ? activity.findViewById(android.R.id.content)
                : activity.findViewById(rootId);
        if (root == null) root = activity.findViewById(android.R.id.content);
        if (root == null) return;

        final View v = root;
        final int baseLeft = v.getPaddingLeft();
        final int baseTop = v.getPaddingTop();
        final int baseRight = v.getPaddingRight();
        final int baseBottom = v.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(v, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(baseLeft + bars.left,
                    baseTop + bars.top,
                    baseRight + bars.right,
                    baseBottom + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(v);
    }

    public static void applySystemBars(Activity activity) {
        applySystemBars(activity, 0);
    }
}
