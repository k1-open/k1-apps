# API Key 检查与使用说明

## 当前检查结果

- 仓库中存在 `secrets.properties.example`，但没有提交真实 `secrets.properties`。
- 未在当前工作树中发现明显的高德、百度或 DeepSeek 真实密钥格式。
- `.gitignore` 已排除 `secrets.properties`、签名文件和 APK/AAB。
- 仍需在完整 Git 历史和 Release 资产中继续扫描，不能只检查当前文件。

## 重要风险

`app/build.gradle` 将以下值写入 `BuildConfig`：

- `AMAP_KEY`
- `BAIDU_APPID`
- `BAIDU_SECRET`
- `DEEPSEEK_KEY`

这些值会进入 APK，反编译后可以被提取。**客户端 Key 不是秘密，不能依赖“没有提交源码”来保护。**

## 开发环境规则

- 每个开发者使用自己的 Key。
- 运行：

  ```powershell
  Copy-Item secrets.properties.example secrets.properties
  ```

- 严禁提交 `secrets.properties`。
- 不在 Issue、截图、日志或 Release 中展示 Key。

## 生产建议

- 百度翻译 Secret 和 DeepSeek Key 应放在服务端，不应进入 APK。
- 高德 Key 应限制 Android 包名、签名指纹和调用配额。
- 推荐由 K1 自有服务端代理翻译、AI 和地图请求。
- 如果 Key 曾出现在公开提交或 APK 中，应立即在服务商控制台撤销并重新生成。

## 发布前检查

```powershell
git ls-files | Select-String "secrets.properties|keystore|jks|p12|pem"
git grep -n -I -E "sk-[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{20,}|AKIA[0-9A-Z]{16}"
```

如发现真实密钥，不要只删除当前文件，必须清理 Git 历史并轮换密钥。
