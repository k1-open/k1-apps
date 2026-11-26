package com.app.glassesApp.nav;

/**
 * 导航控制子模型
 */
public class NavControlChildModel {

    public static final int EXIT_NAV = 0;     // 退出导航
    public static final int CONTINUE_NAV = 1; // 继续导航

    private int navControl = -1;
    private String text;

    public int getNavControl() {
        return navControl;
    }

    public void setNavControl(int navControl) {
        this.navControl = navControl;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }
}
