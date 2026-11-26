package com.app.glassesApp.nav;

/**
 * 导航控制意图解析
 * 识别：退出导航 / 继续导航
 */
public class NavControlScene {

    /**
     * @return NavControlChildModel；navControl=-1 表示非导航控制指令
     */
    public NavControlChildModel parseSceneToChild(String text) {
        String clean = text == null ? "" : text.replace("。", "");
        NavControlChildModel model = new NavControlChildModel();
        model.setText(clean);
        if (clean.equals("退出导航")) {
            model.setNavControl(NavControlChildModel.EXIT_NAV);
        } else if (clean.equals("继续导航")) {
            model.setNavControl(NavControlChildModel.CONTINUE_NAV);
        } else {
            model.setNavControl(-1);
        }
        return model;
    }
}
