package com.app.glassesApp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import utils.VoiceCommandRouter;

/**
 * 仅 debug 构建使用：用 adb 广播模拟一条眼镜语音指令，验证路由链路。
 *   adb shell am broadcast -a com.app.glassesApp.DEBUG_VOICE -p com.app.glassesApp --ei cmd 9
 */
public class DebugVoiceReceiver extends BroadcastReceiver {

    private static final String TAG = "DebugVoiceReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        int cmd = intent.getIntExtra("cmd", -1);
        if (cmd < 0) {
            Log.w(TAG, "缺少 cmd 参数");
            return;
        }
        Log.d(TAG, "模拟语音指令 0x" + Integer.toHexString(cmd));
        VoiceCommandRouter.handle(cmd, 92);
    }
}
