package utils;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;

import com.app.glassesApp.AiAssistantActivity;
import com.app.glassesApp.LoginActivity;
import com.app.glassesApp.NavigationActivity;
import com.app.glassesApp.TodoActivity;
import com.app.glassesApp.TranscribeActivity;
import com.app.glassesApp.TranslateActivity;

import java.util.Map;

public class ControlManager {
    private Map<Integer, View> viewMap;
    public RoomCURD_new curdNew;
    public Context context;
    public ControlManager(Map<Integer, View> viewMap) {
        this.viewMap = viewMap;
    }

    public void bindAllClickEvents(Context MyACtivityContext) {
        curdNew = new RoomCURD_new();
        context = MyACtivityContext;

        // 👉 不再写R.id，key是Activity传过来的id数值,变量名使用ID方便区分
        LinearLayout profileEntry = (LinearLayout) viewMap.get(1001);
        LinearLayout translate = (LinearLayout) viewMap.get(1002);
        LinearLayout navigate = (LinearLayout) viewMap.get(1003);
        LinearLayout transcribe = (LinearLayout) viewMap.get(1004);
        LinearLayout todo = (LinearLayout) viewMap.get(1005);
        LinearLayout aiAssistant = (LinearLayout) viewMap.get(1006);
//        Button btnInsert = (Button) viewMap.get(1002);
//        Button btnQuery = (Button) viewMap.get(1003);


        if(profileEntry != null){
            profileEntry.setOnClickListener(v -> {
                // 入口去登录/注册页；之前这里是占位代码，跳成了翻译页
                context.startActivity(new Intent(context, LoginActivity.class));
            });
        }
        if(translate != null){
            translate.setOnClickListener(v -> {
//                curdNew.roomGetAllUsers.getAllUsers(context);////查询全部（可删除）
                context.startActivity(new Intent(context, TranslateActivity.class));
            });
        }
        if(navigate != null){
            navigate.setOnClickListener(v -> {
//                curdNew.roomGetAllUsers.getAllUsers(context);//查询全部（可删除）
                context.startActivity(new Intent(context, NavigationActivity.class));
            });
        }
        if(transcribe != null){
            transcribe.setOnClickListener(v -> {
                context.startActivity(new Intent(context, TranscribeActivity.class));
            });
        }
        if(todo != null){
            todo.setOnClickListener(v -> {
                context.startActivity(new Intent(context, TodoActivity.class));
            });
        }
        if(aiAssistant != null){
            aiAssistant.setOnClickListener(v -> {
                context.startActivity(new Intent(context, AiAssistantActivity.class));
            });
        }


//        if(btnInsert != null){
//            btnInsert.setOnClickListener(v -> {
//
//            });
//        }
//
//        if(btnQuery != null){
//            btnQuery.setOnClickListener(v -> {
//
//            });
//        }
    }

    public void release() {
        if(viewMap != null){
            for(View v : viewMap.values()){
                v.setOnClickListener(null);
            }
            viewMap.clear();
            viewMap = null;
        }
    }
}
