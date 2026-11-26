package com.app.glassesApp.nav;

/**
 * 导航场景类型常量
 */
public class NavType {
    public static final int NEARBY = 1002;                       // 附近搜索
    public static final int KEYWORD = 1003;                      // 关键字导航
    public static final int NAVIGATION_UNKNOWN_ADDRESS = 1004;   // 没有明确导航地址
    public static final int NAVIGATION_ADDRESS_INVALIDATOR = 1016; // 非法地址
    public static final int CONTROL_NAV = 1020;                  // 控制导航（退出/继续）
    public static final int HOMECOMPANY = 10012;                 // 设置家或者公司
    public static final int GOHOMETOWORK = 10013;                // 回家或者公司
    public static final int LOCATIONCONST = 10014;               // 获取当前位置
}
