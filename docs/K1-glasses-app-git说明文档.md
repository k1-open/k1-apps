# K1-glasses-app Git 说明文档

> 本文档说明本仓库**提交了什么、隐藏（未提交）了什么、这个工程能做什么**，以及拿到代码后如何把它跑起来。
> 对应仓库：`https://github.com/k1-open/k1-apps`，主分支 `main`。当前仓库为 Public Developer Preview。

---

## 1. 提交概览

| 项目                              | 内容                                                |
| ------------------------------- | ------------------------------------------------- |
| 远端仓库                            | `https://github.com/k1-open/k1-apps.git` |
| 分支                              | `main`                                            |
| 包名 / 应用 ID                      | `com.app.glassesApp`                              |
| 工程名                             | `glassesApp`                                      |
| minSdk / targetSdk / compileSdk | 24 / 35 / 35                                      |
| Java                            | 11                                                |
| 版本                              | `1.0`（versionCode 1）                              |

### 提交历史

提交历史和变更原因请以 GitHub 仓库的 Commits 页面为准。

---

## 2. 提交了什么（入库内容）

### 2.1 工程结构

```
glasses_app/
├── app/                        # Android 应用模块
│   ├── build.gradle            # namespace / applicationId / BuildConfig 密钥注入
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/
│       │   │   ├── com/app/glassesApp/      # Activity 与入口
│       │   │   ├── com/app/glassesApp/nav/  # 高德导航能力封装
│       │   │   ├── utils/                   # 协议 / BLE / API / 工具
│       │   │   ├── room/                    # Room 数据库（Entity / Dao）
│       │   │   └── roomCURD/                # 房间增删改查示例
│       │   └── res/                         # 布局、主题、字符串等资源
│       ├── debug/              # 仅 debug 包的调试广播接收器
│       ├── test/               # 单元测试
│       └── androidTest/        # 仪器测试
├── server/                     # 本地语音识别服务（FunASR + FastAPI）
├── gradle/                     # Gradle Wrapper
├── gradlew / gradlew.bat
├── build.gradle / settings.gradle / gradle.properties
├── .gitignore
├── secrets.properties.example  # 空值密钥模板（已入库）
└── README.md
```

### 2.2 核心代码模块（均已入库）

| 模块      | 关键类                                                                                        | 作用                                           |
| ------- | ------------------------------------------------------------------------------------------ | -------------------------------------------- |
| 蓝牙眼镜协议  | `utils/BleManager.java`、`utils/R1Protocol.java`、`utils/GlassesAudioBridge.java`            | 连接 K1 眼镜、收发协议帧、音频桥接                          |
| 导航      | `NavigationActivity` + `nav/` 包下 20 余个类                                                    | 高德路线规划、周边搜索、逆地理编码、关键词搜索、调起高德、后台"边走边刷"持续推送导航帧 |
| 翻译      | `TranslateActivity` + `utils/BaiduTranslateApi.java`                                       | 百度翻译，结果推送到眼镜                                 |
| AI 助手   | `AiAssistantActivity` + `utils/DeepSeekApi.java`                                           | DeepSeek 对话，结果推送                             |
| 转写 / 字幕 | `TranscribeActivity` + `utils/PhoneSpeechSource.java` + `utils/DiarizeApi.java`            | 系统语音识别 + 本地 FunASR 服务                        |
| 待办      | `TodoActivity` / `AddTodoActivity` + `room/TodoEntity.java` / `room/dao/TodoDao.java`      | 本地待办增删改查（Room 持久化）                           |
| 语音控制    | `utils/PhoneVoiceCommand.java`、`utils/VoiceCommandRouter.java`、`utils/ControlManager.java` | 手机麦克风语音指令路由到各界面                              |
| 登录 / 用户 | `LoginActivity` + `room/UserEntity.java`、`ChatSessionEntity.java`、`ChatMessageEntity.java` | 用户与会话/聊天记录表                                  |
| 房间管理    | `roomCURD/` 下 `RoomInstall`、`RoomUpdate`、`RoomGetAllUsers`、`RoomCURD_new`                  | 服务端房间增删改查示例                                  |

### 2.3 服务端（server/）

- `server/main.py`：FastAPI 语音识别服务（FunASR）。
- `server/download_funasr.py`：FunASR 模型下载脚本。
- `server/requirements.txt`、`server/run.bat`：依赖与启动入口。
- `server/test_*.py`：语音识别相关测试脚本。
- `server/修复连接.bat`：自动定位 adb 并建立 `adb reverse` 端口转发，重启 App。

### 2.4 密钥注入机制（已入库的"安全版本"）

真实密钥**不进仓库**，改为构建时从根目录 `secrets.properties` 读取，注入 `BuildConfig`：

```gradle
buildConfigField "String", "AMAP_KEY",     "\"${secret('amap.key')}\""
buildConfigField "String", "BAIDU_APPID",  "\"${secret('baidu.appid')}\""
buildConfigField "String", "BAIDU_SECRET", "\"${secret('baidu.secret')}\""
buildConfigField "String", "DEEPSEEK_KEY", "\"${secret('deepseek.key')}\""
```

对应的调用方（`DeepSeekApi`、`BaiduTranslateApi` 及 `nav/` 下 6 个类）都改为 `com.app.glassesApp.BuildConfig.XXX`，并在未配置时给出中文降级提示，而不是崩溃。

---

## 3. 隐藏了什么（未提交 / 不入库）

以下内容在 `.gitignore` 中，**不应被提交**：

| 类别        | 具体条目                                                          | 说明                             |
| --------- | ------------------------------------------------------------- | ------------------------------ |
| 真实密钥      | `/secrets.properties`                                         | 高德、百度翻译、DeepSeek 三家真实 key，本地独有 |
| 构建产物      | `*.apk`、`*.aab`                                               | 编译出的安装包                        |
| 证书        | `*.jks`、`*.keystore`、`*.p12`、`*.pem`、`*.bks`                  | 签名与私钥                          |
| IDE 配置    | `/.idea/`、`*.iml`、`local.properties`                          | 含本机 JDK/SDK 绝对路径               |
| 构建缓存      | `/build`、`/app/build`、`.gradle`、`.cxx`、`.externalNativeBuild` | 中间产物                           |
| 日志        | `build_log.txt`、`/server/*.log`                               | 运行时日志                          |
| Python 缓存 | `__pycache__/`、`/server/__pycache__/`                         | 字节码缓存                          |

### 为什么隐藏这些

1. **密钥**：一旦提交进 Git 历史，即使后续删除，历史里仍可检索到；这是最大的泄露风险。
2. **APK / 签名证书**：二进制大文件会污染仓库；签名私钥泄露等于把发布权交给别人。
3. **本机路径 / IDE 配置**：换机器会失效，且暴露个人目录结构与用户名。
4. **日志**：可能夹带请求 URL、密钥、个人信息等敏感内容。

### 已提交的"空模板"

`secrets.properties.example` 是**入库的**，只有空值和三家平台的申请地址注释，供协作者复制后填入自己的 key。

### 提交内容安全核对结论

对远端 `main` 分支做了全文检查：

- 无 `secrets.properties`（真实密钥）
- 无 `.apk` / `.aab`
- 无 `.jks` / `.keystore` / `.p12` / `.pem` / `.bks`
- 无 `build_log.txt`、无 `.idea/`、无 `server/*.log`
- 当前工作树未发现明显的高德、百度或 DeepSeek 真实密钥格式；仍需对完整 Git 历史和 Release 资产执行 Secret Scanning

---

## 4. 这个能做什么（功能清单）

### 4.1 手机端 App

1. **导航**

   - 高德路线规划、驾车导航（`RoutePlanApi`）
   - 周边搜索（`NeighborhoodSearch`）、关键词搜索（`GaodeKeyWordSearch`）
   - 地理编码 / 逆地理编码（`GeocodingApi` / `ReverseGeography`）
   - 一键调起高德 App 导航（`AmapNavigator`、`GaodeBroadcasting`）
   - 后台"边走边刷"：前台服务持续定位并推送导航帧（`NavPushService`）

2. **翻译**

   - 接入百度翻译，输入文本返回译文，并可推送到眼镜显示（0x15 帧）

3. **AI 助手**

   - 接入 DeepSeek 大模型对话，结果推送眼镜

4. **转写 / 字幕**

   - 手机麦克风 → 系统 `SpeechRecognizer` 或本地 FunASR 服务 → 实时转写

5. **待办**

   - 本地待办的增、删、改、查，Room 数据库持久化

6. **语音控制**

   - 用手机麦克风说指令，路由跳转到导航 / 翻译 / 待办 / 转写等界面

### 4.2 眼镜端（配合 K1 智能眼镜）

- BLE 连接与协议帧收发（`BleManager` / `R1Protocol`）
- 导航帧（0x10）、翻译帧（0x15）等推送到眼镜
- 眼镜音频桥接（`GlassesAudioBridge`）

### 4.3 服务端

- 本地跑 FunASR 语音识别服务，供 App 转写调用
- `修复连接.bat` 一键建立 adb 端口转发并重启 App

### 4.4 调试能力（仅 debug 包）

通过 adb 广播模拟眼镜 / 语音指令，无需真机眼镜即可联调：

```powershell
# 模拟导航推送
adb shell am broadcast -a com.app.glassesApp.DEBUG_NAV -p com.app.glassesApp --es name 家 --es addr 某某地址 --ed lat 39.9 --ed lon 116.4

# 模拟位置更新
adb shell am broadcast -a com.app.glassesApp.DEBUG_NAV_POS -p com.app.glassesApp

# 模拟语音指令
adb shell am broadcast -a com.app.glassesApp.DEBUG_VOICE -p com.app.glassesApp --ei cmd 9

# 模拟翻译
adb shell am broadcast -a com.app.glassesApp.DEBUG_TRANSLATE -p com.app.glassesApp
```

> 说明：这些广播接收器只在 `app/src/debug/` 下，release 包不包含。

---

## 5. 拿到代码后如何跑起来

### 5.1 环境要求

- Android Studio（Gradle 8+，JDK 17 及以上）
- Android SDK（compileSdk 35）
- 一台 Android 手机（minSdk 24）或 K1 智能眼镜
- 需要联网访问高德 / 百度翻译 / DeepSeek；如需本地转写还需 Python 环境

### 5.2 配置密钥（必须）

1. 复制模板：

   ```
   复制 secrets.properties.example 为 secrets.properties
   ```
2. 填入三家平台的 key：

   ```properties
   amap.key=你的高德Web服务key
   baidu.appid=你的百度翻译APPID
   baidu.secret=你的百度翻译密钥
   deepseek.key=你的DeepSeek key
   ```
3. 不填也能编译通过（`BuildConfig` 为空字符串），但对应功能会提示"未配置"，不会崩溃。

### 5.3 编译

```powershell
# 设置 JAVA_HOME 后构建 debug 包
$env:JAVA_HOME="C:\path\to\jdk-17"
cd <repo-root>
.\gradlew.bat :app:assembleDebug
# 产物：app\build\outputs\apk\debug\app-debug.apk
```

### 5.4 安装与启动

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell monkey -p com.app.glassesApp -c android.intent.category.LAUNCHER 1
```

### 5.5 启动本地语音识别服务（可选）

```powershell
cd server
pip install -r requirements.txt
Copy-Item .env.example .env
python download_funasr.py   # 首次需下载模型
run.bat                     # 或 python main.py
```

### 5.6 眼镜连接

- App 内扫描并连接 K1 眼镜（BLE）。
- 如走 USB 调试，先运行 `server\修复连接.bat` 建立端口转发。

---

## 6. 安全与合规注意事项

1. **密钥仍然敏感**：`BuildConfig` 里的字符串会打进 APK，反编译可读出，这是客户端直连 API 的固有代价。务必在服务商侧做限制：
   - 高德：绑定包名、签名指纹、IP 白名单或调用量限制
   - DeepSeek：服务端代理、余额监控和调用量限制
   - 百度翻译：Secret 不应进入生产 APK

2. **旧密钥处理**：若历史版本泄露过 Key，需在服务商控制台重置；被多个应用共用的 Key 不能直接删除，需先迁移或等待静默期。

3. **本地数据**：当前示例把用户名、邮箱、手机号和密码保存在本机 Room 数据库。生产版本必须改为安全账号体系、密码哈希或系统安全存储，并关闭或限制自动备份。

4. **网络传输**：`usesCleartextTraffic=true` 和默认 `http://127.0.0.1:8000` 仅用于本地/局域网调试。正式版本应使用 HTTPS，并限制服务端 CORS、鉴权和上传大小。

5. **仓库公开边界**：不要提交 `secrets.properties`、`local.properties`、签名文件、APK/AAB、客户录音、转写文本、设备标识或位置数据。提交历史中的密钥即使后续删除也可能被检索到。

6. **提交作者信息**：如不希望公开个人邮箱，请在提交前配置 GitHub noreply 邮箱。

*本文档随仓库维护，工程结构或配置变化时请同步更新。*
