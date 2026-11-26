# K1 FunASR Service

语音转写和说话人分离服务。完整说明见 [../docs/SERVER.md](../docs/SERVER.md)。

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
Copy-Item .env.example .env
python download_funasr.py
python main.py
```

服务默认监听 `0.0.0.0:8000`，仅用于本地或局域网开发。公网部署前必须增加 HTTPS、鉴权和访问限制。
