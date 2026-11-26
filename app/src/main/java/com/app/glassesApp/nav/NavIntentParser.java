package com.app.glassesApp.nav;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

/**
 * 导航意图总入口
 *
 * 输入一句自然语言，输出：
 * - NavChildMode.type = NavType 常量（NEARBY / KEYWORD / UNKNOWN / INVALID / CONTROL_NAV / GOHOMETOWORK / HOMECOMPANY / LOCATIONCONST）
 * - location 为目的地文本
 */
public class NavIntentParser {

    private final NavScene navScene;
    private final NavControlScene navControlScene;

    public NavIntentParser(Context context) {
        navScene = new NavScene(context);
        navControlScene = new NavControlScene();
    }

    /**
     * 判断文本是否属于导航/位置相关指令
     */
    public static boolean isNavRelated(String text) {
        if (text == null || text.trim().isEmpty()) {
            return false;
        }
        String t = text.trim();
        // 导航控制
        if (t.replace("。", "").equals("退出导航") || t.replace("。", "").equals("继续导航")) {
            return true;
        }
        // 回家/回公司
        if (!GoHomeOrWorkProcessing.recognizeIntent(t).equals("unknown")) {
            return true;
        }
        // 设置家/公司
        if ((t.contains("设置") && t.contains("公司")) || t.contains("设置家")) {
            return true;
        }
        // 当前位置
        if (isLocationQuery(t)) {
            return true;
        }
        // 导航指令前缀
        String[] starts = {"导航到", "去", "我要去", "带我去", "帮我找", "附近有", "我想去", "附近的", "导航去", "导航", "我要去"};
        for (String s : starts) {
            if (t.startsWith(s) && t.length() > s.length()) {
                return true;
            }
        }
        // "去"后面有内容且不是无效词
        if (t.startsWith("去") && t.length() > 1 && !isInvalidNavWord(t.substring(1))) {
            return true;
        }
        // POI 类型词（如"医院""加油站"）也算导航意图
        String[] poiWords = {"医院", "诊所", "卫生院", "加油站", "充电站", "超市", "商场", "便利店",
                "停车场", "银行", "药店", "餐厅", "酒店"};
        for (String w : poiWords) {
            if (t.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInvalidNavWord(String afterWord) {
        String s = afterWord.trim();
        return s.isEmpty()
                || s.equals("哪里") || s.equals("哪儿") || s.equals("什么地方")
                || s.equals("家") || s.equals("家里") || s.equals("公司")
                || s.equals("玩") || s.equals("吃饭") || s.equals("睡觉") || s.equals("逛街");
    }

    /**
     * 判断是否为"我在哪/当前位置"查询
     */
    private static boolean isLocationQuery(String userInput) {
        String t = userInput.toLowerCase()
                .replaceAll("[?？,.!！]", "")
                .trim();
        String[] keywords = {"我在哪", "我的位置", "当前位置", "这是哪里", "我的地址", "当前坐标",
                "我在哪儿", "这是啥地方", "我在啥位置", "where am i", "my location", "current position"};
        for (String k : keywords) {
            if (t.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析导航意图
     *
     * @return NavChildMode（type=NavType 常量，location=目的地文本）
     */
    public NavChildMode parse(String text) {
        if (text == null) {
            text = "";
        }
        String t = text.trim();

        // 1. 导航控制：退出/继续
        NavControlChildModel control = navControlScene.parseSceneToChild(t);
        if (control.getNavControl() != -1) {
            NavChildMode mode = new NavChildMode();
            mode.setType(NavType.CONTROL_NAV);
            mode.setLocation(control.getNavControl() == NavControlChildModel.EXIT_NAV ? "exit" : "continue");
            mode.setEntities(new java.util.ArrayList<>());
            return mode;
        }

        // 2. 回家/回公司
        String homeWork = GoHomeOrWorkProcessing.recognizeIntent(t);
        if (!homeWork.equals("unknown")) {
            NavChildMode mode = new NavChildMode();
            mode.setType(NavType.GOHOMETOWORK);
            mode.setLocation(homeWork); // home / work
            mode.setEntities(new java.util.ArrayList<>());
            return mode;
        }

        // 3. 设置家/公司
        if ((t.contains("设置") && t.contains("公司")) || t.contains("设置家")) {
            NavChildMode mode = new NavChildMode();
            mode.setType(NavType.HOMECOMPANY);
            mode.setLocation(t.contains("公司") ? "work" : "home");
            mode.setEntities(new java.util.ArrayList<>());
            return mode;
        }

        // 4. 当前位置
        if (isLocationQuery(t)) {
            NavChildMode mode = new NavChildMode();
            mode.setType(NavType.LOCATIONCONST);
            mode.setLocation(t);
            mode.setEntities(new java.util.ArrayList<>());
            return mode;
        }

        // 5. 普通导航（附近/关键字）
        NavChildMode nav = navScene.parseSceneToChild(t);
        if (nav.getType() == null) {
            nav.setType(NavType.NAVIGATION_UNKNOWN_ADDRESS);
        }
        return nav;
    }
}
