# 构建说明

## 工具版本

- JDK 17
- Android SDK 35
- Gradle 8.10.2，使用仓库内 Wrapper
- Android Gradle Plugin 8.8.0
- minSdk 24，targetSdk 35

## 1. 准备配置

在仓库根目录执行：

```powershell
Copy-Item secrets.properties.example secrets.properties
```

填写：

```properties
amap.key=你的高德 Web 服务 Key
baidu.appid=你的百度翻译 AppID
baidu.secret=你的百度翻译 Secret
deepseek.key=你的 DeepSeek Key
```

`secrets.properties` 不应提交到 GitHub。

## 2. Debug 构建

```powershell
.\gradlew.bat clean assembleDebug
```

APK 路径：

```text
app/build/outputs/apk/debug/app-debug.apk
```

安装到设备：

```powershell
adb install -r appuild\outputspk\debugpp-debug.apk
```

## 3. Release 构建

Release 签名文件、密码和 `local.properties` 不得提交到仓库。

```powershell
.\gradlew.bat assembleRelease
```

正式发布前必须完成：

- 使用独立 release keystore
- 将第三方 API 调用迁移到受控服务端
- 关闭仅用于本地调试的明文 HTTP
- 审查备份、日志和本地密码存储
- 运行依赖和许可证审计
- 在真实设备完成 BLE、定位、录音和服务端联调

## 4. 服务端

服务端是可选组件。需要语音转录时，按 [SERVER.md](SERVER.md) 启动。

## 5. 常见问题

### 找不到 Java

确认 JDK 17 已安装，并设置 `JAVA_HOME`，或将 JDK 加入 `PATH`。

### 找不到 Android SDK

在 Android Studio 中安装 Android SDK 35，并创建 `local.properties`：

```properties
sdk.dir=你的 Android SDK 路径
```

`local.properties` 不应提交到 GitHub。

### 构建时出现空 API Key

确认根目录存在 `secrets.properties`，并且键名与 `secrets.properties.example` 一致。
