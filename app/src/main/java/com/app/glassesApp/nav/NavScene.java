package com.app.glassesApp.nav;

import android.content.Context;
import android.util.Log;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 导航意图解析
 *
 * 解析结果：把自然语言文本转成导航类型 + 目的地
 * - POI 类型（医院/加油站/超市等）→ 附近搜索
 * - 含"附近/周围"等 → 附近搜索
 * - 明确地址 → 高德校验 → 关键字导航 / 非法地址
 * - 无效词 / 空 → 未知地址
 */
public class NavScene {

    public static String addressLocation;

    private final Context context;

    public NavScene(Context context) {
        this.context = context;
    }

    // POI 类型：医院、超市等，走附近导航
    private final List<String> poiTypes = Arrays.asList(
            "医院", "诊所", "卫生院",
            "加油站", "充电站",
            "超市", "商场", "便利店",
            "停车场", "公厕",
            "银行", "药店", "餐厅", "酒店"
    );

    // 无效词：不走导航
    private final List<String> invalidWords = Arrays.asList(
            "哪里", "哪儿", "什么地方", "哪边", "单位",
            "玩", "吃饭", "睡觉", "逛街"
    );

    // 导航指令前缀
    private final String[] navStart = {"导航到", "去", "我要去", "带我去", "帮我找", "附近有", "我想去", "附近的", "导航去", "导航"};

    // 泛指区域词（附近搜索触发词）
    private final List<String> generalAreaWords = Arrays.asList("附近", "周围", "周边", "这里", "那里", "当前位置", "最近");

    /**
     * 解析文本为导航模型
     *
     * @return NavChildMode，type 为 NavType 常量，location 为目的地文本
     */
    public NavChildMode parseSceneToChild(String text) {
        NavChildMode navChildMode = new NavChildMode();
        String input = text == null ? "" : text.trim();

        // 提取地址
        String address = extractLocation(input).trim();

        // 1. POI 类型 → 强制附近导航
        if (isPoiType(address)) {
            navChildMode.setLocation(address);
            navChildMode.setType(NavType.NEARBY);
            return navChildMode;
        }

        // 2. 附近搜索
        if (isNearbySearch(input)) {
            Log.d("导航地址", "parseSceneToChild: " + address);
            navChildMode.setLocation(address.isEmpty() ? input : address);
            navChildMode.setType(NavType.NEARBY);
            return navChildMode;
        }

        // 3. 无效词 → 不识别为地址
        if (address.isEmpty() || address.equals("。") || address.equals("导航到") || isInvalidWord(address)) {
            navChildMode.setType(NavType.NAVIGATION_UNKNOWN_ADDRESS);
            NavScene.addressLocation = address;
            return navChildMode;
        }

        // 4. 明确地址 → 异步高德校验
        final boolean[] isTextValid = {false};
        CountDownLatch latch = new CountDownLatch(1);
        new LocationValidator().validateAddress(address, isValid -> {
            isTextValid[0] = isValid;
            Log.e("地址2", "parseSceneToChild: " + isValid);
            latch.countDown();
        });
        try {
            latch.await(8, TimeUnit.SECONDS);
            if (isTextValid[0]) {
                NavScene.addressLocation = address;
                navChildMode.setLocation(address);
                navChildMode.setType(NavType.KEYWORD);
            } else {
                navChildMode.setType(NavType.NAVIGATION_ADDRESS_INVALIDATOR);
            }
        } catch (InterruptedException e) {
            navChildMode.setType(NavType.NAVIGATION_ADDRESS_INVALIDATOR);
        }
        return navChildMode;
    }

    /**
     * 提取地点（基于指令前缀拆分）
     */
    private String extractLocation(String input) {
        for (String start : navStart) {
            if (input.contains(start)) {
                String[] split = input.split(start);
                Log.e("result", " 90 : " + split.length);
                if (split.length > 1) {
                    return split[1].trim();
                }
                return "";
            }
        }
        return input.trim();
    }

    private boolean isNearbySearch(String input) {
        for (String word : generalAreaWords) {
            if (input.contains(word)) {
                return true;
            }
        }
        return false;
    }

    // 判断是否为 POI 类型
    private boolean isPoiType(String word) {
        for (String type : poiTypes) {
            if (word.contains(type)) {
                return true;
            }
        }
        return false;
    }

    // 判断是否为无效词
    private boolean isInvalidWord(String word) {
        for (String w : invalidWords) {
            if (word.equals(w) || word.contains(w)) {
                return true;
            }
        }
        return false;
    }
}
