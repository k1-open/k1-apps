package room;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * 用户信息表
 * username 设置唯一索引，用于用户名唯一性验证
 */
@Entity(tableName = "users")
public class UserEntity {

    @PrimaryKey(autoGenerate = true)
    private long id;//唯一自增id

    private String username;//用户名

    private String email;//邮箱

    private String phone;//电话号码

    private String password;// PBKDF2 哈希值，禁止保存明文密码

    //构造方法
    public UserEntity(String username, String email, String phone, String password) {
        this.username = username;
        this.email = email;
        this.phone = phone;
        this.password = password;
    }
    //无参构造方法
    public UserEntity(){}

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
