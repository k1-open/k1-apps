package roomCURD;

import static android.content.ContentValues.TAG;

import android.content.Context;
import android.util.Log;

import java.util.List;

import room.UserEntity;
import utils.DBHelper;
import utils.ListUtils;

public class RoomGetAllUsers {
    public void getAllUsers(Context context){
        DBHelper.getInstance(context).getAllUser(new DBHelper.OnResultCallback<List<UserEntity>>() {
            @Override
            public void onSuccess(List<UserEntity> result) {
                String [] userName = ListUtils.listToStringArray(result,UserEntity::getUsername );
                if (userName.length<=0){
                    Log.d(TAG, "用户数据为空！！");
                    return;
                }else {
                    for (String s : userName) {
                        Log.d("用户名", "initRoom: " + s);
                    }
                }
            }

            @Override
            public void onError(Exception e) {
                Log.d(TAG, "onError: 查询失败");
            }
        });
    }
}
