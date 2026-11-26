package com.app.glassesApp;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import room.UserEntity;
import utils.DBHelper;

/**
 * 登录 / 注册页
 *
 * 布局用的是项目里现成的 activity_login.xml（之前只有布局、没有 Activity，
 * 所以主界面「完善信息」只能被临时指去翻译页）。
 * 数据落在本机 users 表，登录态只记在本机 SharedPreferences。
 */
public class LoginActivity extends AppCompatActivity {

    private static final String PREFS = "user";
    private static final String KEY_USERNAME = "login_username";

    private EditText etUsername;
    private EditText etPassword;
    private EditText etPhone;
    private EditText etEmail;
    private TextView tvCheck;
    private DBHelper db;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable checkTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_login);

        db = DBHelper.getInstance(this);
        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        etPhone = findViewById(R.id.etPhone);
        etEmail = findViewById(R.id.etEmail);
        tvCheck = findViewById(R.id.tvUsernameCheck);

        View btnLogin = findViewById(R.id.btnLogin);
        View btnRegister = findViewById(R.id.btnRegister);

        // 让内容避开状态栏和导航栏
        final View root = findViewById(R.id.loginRoot);
        final int baseTop = root.getPaddingTop();
        final int baseBottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), baseTop + bars.top,
                    v.getPaddingRight(), baseBottom + bars.bottom);
            return insets;
        });

        btnLogin.setOnClickListener(v -> doLogin());
        btnRegister.setOnClickListener(v -> doRegister());
        etUsername.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                scheduleNameCheck();
            }
        });

        String last = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_USERNAME, "");
        if (!TextUtils.isEmpty(last)) {
            etUsername.setText(last);
            etUsername.setSelection(last.length());
        }
    }

    /** 输入停顿 400ms 再查重，避免每敲一个字都读库 */
    private void scheduleNameCheck() {
        if (checkTask != null) {
            handler.removeCallbacks(checkTask);
        }
        String name = etUsername.getText().toString().trim();
        if (TextUtils.isEmpty(name)) {
            tvCheck.setVisibility(View.INVISIBLE);
            return;
        }
        checkTask = () -> db.findUserByName(name, new DBHelper.OnResultCallback<UserEntity>() {
            @Override
            public void onSuccess(UserEntity user) {
                if (isFinishing() || isDestroyed()) return;
                tvCheck.setVisibility(View.VISIBLE);
                if (user == null) {
                    tvCheck.setText(R.string.username_check_ok);
                    tvCheck.setTextColor(0xFF8C97A8);
                } else {
                    // 登录页里"已存在"是好事，不提示成错误
                    tvCheck.setText(R.string.username_exists_hint);
                    tvCheck.setTextColor(0xFF8C97A8);
                }
            }

            @Override
            public void onError(Exception e) {
            }
        });
        handler.postDelayed(checkTask, 400);
    }

    private void doLogin() {
        String name = etUsername.getText().toString().trim();
        String pwd = etPassword.getText().toString();
        if (TextUtils.isEmpty(name)) {
            toast(R.string.username_check_empty);
            return;
        }
        if (TextUtils.isEmpty(pwd)) {
            toast(R.string.login_need_password);
            return;
        }
        db.loginUser(name, pwd, new DBHelper.OnResultCallback<UserEntity>() {
            @Override
            public void onSuccess(UserEntity user) {
                if (isFinishing() || isDestroyed()) return;
                if (user == null) {
                    toast(R.string.login_failed);
                    return;
                }
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_USERNAME, user.getUsername()).apply();
                toast(R.string.login_ok);
                finish();
            }

            @Override
            public void onError(Exception e) {
                toast(R.string.login_failed);
            }
        });
    }

    private void doRegister() {
        final String name = etUsername.getText().toString().trim();
        String pwd = etPassword.getText().toString();
        final String phone = etPhone.getText().toString().trim();
        final String email = etEmail.getText().toString().trim();

        if (TextUtils.isEmpty(name)) {
            toast(R.string.username_check_empty);
            return;
        }
        if (TextUtils.isEmpty(pwd)) {
            toast(R.string.login_need_password);
            return;
        }
        db.findUserByName(name, new DBHelper.OnResultCallback<UserEntity>() {
            @Override
            public void onSuccess(UserEntity exist) {
                if (isFinishing() || isDestroyed()) return;
                if (exist != null) {
                    toast(R.string.username_check_taken);
                    return;
                }
                db.insertUser(new UserEntity(name, email, phone, pwd),
                        new DBHelper.OnResultCallback<Void>() {
                            @Override
                            public void onSuccess(Void v) {
                                if (isFinishing() || isDestroyed()) return;
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putString(KEY_USERNAME, name).apply();
                                toast(R.string.register_ok);
                                finish();
                            }

                            @Override
                            public void onError(Exception e) {
                                toast(R.string.register_failed);
                            }
                        });
            }

            @Override
            public void onError(Exception e) {
                toast(R.string.register_failed);
            }
        });
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }
}
