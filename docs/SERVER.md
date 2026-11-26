# 服务端说明

服务端是一个可选的本地 FastAPI 服务，提供语音转文字和说话人分离接口。

## 目录

```text
server/
├── main.py
├── download_funasr.py
├── requirements.txt
├── .env.example
└── run.bat
```

## 依赖

建议使用独立 Python 虚拟环境：

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r server
equirements.txt
```

服务端依赖 FunASR、ModelScope、PyTorch、FastAPI 和音频处理库。模型权重不随仓库分发。

## 配置

复制配置模板：

```powershell
Copy-Item server\.env.example server\.env
```

常用变量：

```text
K1_FUNASR_DIR=服务器模型目录
K1_SERVER_HOST=0.0.0.0
K1_SERVER_PORT=8000
K1_CORS_ORIGINS=*
K1_CORS_ALLOW_CREDENTIALS=false
```

如果不需要局域网访问，建议设置 `K1_SERVER_HOST=127.0.0.1`，并通过 USB 反向端口调试：

```powershell
adb reverse tcp:8000 tcp:8000
```

## 下载模型

```powershell
python server\download_funasr.py
```

模型目录由 `K1_FUNASR_DIR` 指定。确认 FunASR、ModelScope、说话人模型和相关音频模型的使用许可后再分发或部署。

## 启动

```powershell
python server\main.py
```

Windows 也可以：

```powershell
$env:K1_PYTHON="python"
server
un.bat
```

## 接口

- `GET /health`
- `POST /diarize`
- 流式接口以仓库内实现为准

手机连接方式：

- USB：

  ```powershell
  adb reverse tcp:8000 tcp:8000
  ```

- 同一局域网：在 App 的转录设置中填入电脑局域网地址，例如：

  ```text
  http://192.168.1.10:8000
  ```

## 安全限制

当前服务是开发/局域网工具，不是公网生产服务。公网部署前必须增加：

- HTTPS
- 鉴权
- 上传大小和音频格式限制
- 限流
- CORS 白名单
- 日志脱敏
- 录音和转写数据删除策略

## Release 构建网络策略

- Release 构建默认关闭明文 HTTP，不能直接访问 `http://127.0.0.1:8000` 或局域网 HTTP 地址。
- Debug 构建才允许本地明文服务，便于 `adb reverse` 和局域网联调。
- 生产部署必须使用 HTTPS，并把第三方 API Key 放在服务端。
- 本地 FastAPI 服务不得直接暴露到公网。

