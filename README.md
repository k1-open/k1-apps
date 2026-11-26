# K1 Android App

K1 外挂式智能眼镜 Android 示例应用，用于 BLE 连接、导航、翻译、语音转录、提词、AI 助手、待办和通知联调。

> **状态：Public Developer Preview。** 当前工程用于开发和联调示例，尚未完成生产发布、完整安全审计和 CI 构建验证。

## 功能

- BLE 扫描、连接、重连和 K1 协议通信
- 导航信息推送到眼镜
- 百度翻译和高德地图集成
- FunASR 语音转录和说话人分离
- AI 助手
- 提词和通知
- 本地待办和 Room 数据库
- 调试用语音指令模拟

## 仓库结构

```text
app/                Android 应用
server/             可选 FunASR 转录服务
gradle/             Gradle Wrapper 和版本目录
secrets.properties.example  API Key 示例，不包含真实密钥
docs/               构建、权限、服务端和 API Key 说明
```

## 环境要求

- JDK 17
- Android Studio 或 Android SDK 35
- Gradle 8.10.2，建议使用仓库内 Wrapper
- Android 设备或模拟器，minSdk 24
- Python 3.10+，仅在使用语音转录服务时需要

## 快速开始

1. 复制配置模板：

   ```powershell
   Copy-Item secrets.properties.example secrets.properties
   ```

2. 在 `secrets.properties` 填入自己的高德、百度翻译和 DeepSeek 配置。不要提交该文件。

3. 执行 Debug 构建：

   ```powershell
   .\gradlew.bat assembleDebug
   ```

4. APK 位于：

   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```

5. 或使用 Android Studio 打开根目录并运行 `app`。

详细构建说明见 [docs/BUILD.md](docs/BUILD.md)。

## 仓库说明

- [K1-glasses-app Git 说明文档](docs/K1-glasses-app-git说明文档.md)：提交范围、工程结构、功能、运行方式和安全边界
- [生产安全边界](docs/PRODUCTION_SECURITY.md)：账号、API Key、HTTP、日志和发布要求

## 服务端

语音转录和说话人分离使用可选的本地 FunASR 服务：

- [服务端说明](docs/SERVER.md)
- [服务端快速入口](server/README.md)

默认连接 `http://127.0.0.1:8000`，可通过 USB `adb reverse` 或局域网地址连接。

## 权限

应用会请求蓝牙、定位、录音、通知和前台定位服务权限。每项权限的用途和数据处理方式见 [权限说明](docs/PERMISSIONS.md)。

## API Key 与安全

- `secrets.properties` 已被 `.gitignore` 排除
- 仓库只保留 `secrets.properties.example`
- 客户端 `BuildConfig` 中的 Key 可以从 APK 中提取，不能视为秘密
- 生产版本不应在客户端内置百度 Secret 或 DeepSeek Key
- API Key 风险与迁移建议见 [API Key 说明](docs/API_KEYS.md)
- 生产环境安全清单见 [生产安全边界](docs/PRODUCTION_SECURITY.md)

## 当前已知限制

- 尚未完成干净环境的 Android 构建验证和 CI
- 登录数据保存在本地 Room 数据库，密码已改为 PBKDF2 加盐哈希；仍不是完整生产账号体系
- Release 构建默认关闭明文 HTTP，仅 Debug 允许本地 FastAPI 调试
- 客户端第三方 API Key 仍可被反编译提取，生产版必须使用自有服务端代理
- 仍需完成依赖审计、隐私说明、签名发布和第三方许可证核对

## 许可证

K1 原创代码采用 [Apache License 2.0](LICENSE)。

第三方组件和服务仍遵循其原始许可证，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 社区与商业合作

- 贡献指南：https://github.com/k1-open/.github/blob/main/CONTRIBUTING.md
- 支持说明：https://github.com/k1-open/.github/blob/main/SUPPORT.md
- 安全政策：https://github.com/k1-open/.github/blob/main/SECURITY.md
- 邮箱：liuzemin@intel-platform.com
- 固定电话：26405693
