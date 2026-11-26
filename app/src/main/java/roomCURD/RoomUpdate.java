package roomCURD;

import android.content.Context;
import android.util.Log;

import room.UserEntity;
import utils.DBHelper;
import static android.content.ContentValues.TAG;
public class RoomUpdate {
    public void update(Context context){
        UserEntity userEntity = new UserEntity("demo","","","demo1234");
        DBHelper.getInstance(context).updateUser(userEntity, new DBHelper.OnResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                Log.d(TAG, "onSuccess: 更新成功");
            }

            @Override
            public void onError(Exception e) {
                Log.d(TAG, "onError: 更新失败");
            }
        });
    }
}
