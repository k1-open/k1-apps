package room.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

import room.UserEntity;
@Dao
public interface UserDao {

    /**
     * 注册：插入新用户，返回自增 id（-1 表示失败）
     */
    @Insert
    long insert(UserEntity userEntity);

    /**
     * 用户名唯一性验证：按用户名精确查询
     */
    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    UserEntity findByName(String username);

    /**
     * 查询用户信息
     */
    @Query("SELECT * FROM users")
    List<UserEntity> getAllUsers();
    //修改密码，电话，邮箱
    @Update
    void updateUser(UserEntity user);
}
