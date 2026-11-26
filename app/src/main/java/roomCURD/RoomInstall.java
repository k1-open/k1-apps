package roomCURD;

import static android.content.ContentValues.TAG;

import android.content.Context;
import android.util.Log;

import room.UserEntity;
import utils.DBHelper;

public class RoomInstall {
    public void Install(Context context) {
        UserEntity userEntity = new UserEntity("demo","","","demo1234");
        DBHelper.getInstance(context).insertUser(userEntity, new DBHelper.OnResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                Log.d(TAG, "onSuccess: 新增成功");
            }

            @Override
            public void onError(Exception e) {
                Log.d(TAG, "onError: 新增失败");
            }
        });
    }
}
