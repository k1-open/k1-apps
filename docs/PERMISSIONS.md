# 权限与数据处理说明

## 权限列表

| 权限 | 用途 | 触发场景 |
|---|---|---|
| `INTERNET` | 调用地图、翻译、AI 和本地转录服务 | 使用网络功能时 |
| `RECORD_AUDIO` | 采集手机或眼镜音频进行语音转写 | 开启转录功能时 |
| `BLUETOOTH`、`BLUETOOTH_ADMIN` | Android 11 及以下扫描和连接 K1 | 连接眼镜时 |
| `BLUETOOTH_SCAN` | Android 12+ 扫描 K1 | 添加设备时 |
| `BLUETOOTH_CONNECT` | Android 12+ 连接 K1 | 添加设备时 |
| `ACCESS_FINE_LOCATION` | 导航定位及部分系统 BLE 扫描要求 | 使用导航或扫描设备时 |
| `ACCESS_COARSE_LOCATION` | 辅助定位 | 使用导航时 |
| `FOREGROUND_SERVICE` | 后台持续推送导航数据 | 启动导航推送服务时 |
| `FOREGROUND_SERVICE_LOCATION` | Android 14+ 后台定位服务 | 启动导航推送服务时 |
| `POST_NOTIFICATIONS` | 显示语音、导航和前台服务通知 | Android 13+ |

## 数据流

- 音频可能上传到用户配置的 FunASR 本机服务，用于转写和说话人分离。
- 定位数据用于地图导航和路线计算。
- 翻译文本可能发送到百度翻译。
- AI 对话可能发送到 DeepSeek 或其他配置的模型服务。
- 待办、对话和用户信息保存在本机 Room 数据库。
- 当前示例的用户名、邮箱、手机号和密码保存在本机数据库，生产版本必须改用安全账号体系。

## 公开或生产前的安全要求

1. 不要在生产环境中使用 `usesCleartextTraffic=true`。
2. 默认关闭 Android 自动备份，或排除用户数据库和敏感 SharedPreferences。
3. 不要把密码明文存入 Room；使用后端登录、密码哈希或系统安全存储。
4. 在隐私政策中说明录音、定位、转写、AI 请求和数据保存期限。
5. 服务端需要鉴权、限流、上传大小限制和 CORS 白名单。
6. 不要把客户录音、转写文本、设备标识或位置数据提交到 Issue。
