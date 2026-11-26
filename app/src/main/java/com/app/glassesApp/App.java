package com.app.glassesApp;

import android.app.Application;

import utils.DiarizeApi;
import utils.VoiceCommandRouter;

/**
 * 进程级初始化：把眼镜语音指令的路由装起来，
 * 这样不管当前停在哪个页面（甚至 App 在后台）都能响应 0x01 语音指令。
 */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        VoiceCommandRouter.install(this);
        // 读回转写服务器地址（默认 127.0.0.1:8000，可在转写页修改）
        DiarizeApi.init(this);
    }
}
