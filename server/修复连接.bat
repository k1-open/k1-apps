@echo off

setlocal

chcp 936 >nul

rem ===== 自动定位 adb：优先 PATH，其次 ANDROID_HOME / ANDROID_SDK_ROOT / 本机默认 SDK 目录 =====
set "ADB="
for /f "delims=" %%i in ('where adb 2^>nul') do if not defined ADB set "ADB=%%i"
if not defined ADB if defined ANDROID_HOME if exist "%ANDROID_HOME%\platform-tools\adb.exe" set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
if not defined ADB if defined ANDROID_SDK_ROOT if exist "%ANDROID_SDK_ROOT%\platform-tools\adb.exe" set "ADB=%ANDROID_SDK_ROOT%\platform-tools\adb.exe"
if not defined ADB if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"

rem ===== 设备序列号：可用第一个参数传入，否则自动取当前连接的第一台 =====
set "SN=%~1"

echo ============================================
echo   R1 眼镜 - 手机 - 电脑 连接自检
echo ============================================
echo.

echo [1/4] 检查手机是否在线...
if not defined ADB (
  echo    找不到 adb：请把 platform-tools 加入 PATH，或设置 ANDROID_HOME 后重跑。
  goto :end
)
echo    adb：%ADB%
"%ADB%" devices

if not defined SN (
  for /f "skip=1 tokens=1" %%d in ('"%ADB%" devices') do if not defined SN set "SN=%%d"
)
if not defined SN (
  echo    没检测到设备：插好 USB 线、确认已允许 USB 调试，然后重跑本脚本。
  goto :end
)

"%ADB%" -s %SN% get-state >nul 2>&1
if errorlevel 1 (
  echo    设备 %SN% 未就绪：插好 USB 线、确认已允许 USB 调试，然后重跑本脚本。
  goto :end
)
echo    设备 %SN% 在线。
echo.

echo [2/4] 重建端口反向映射 8000...
"%ADB%" -s %SN% reverse --remove-all >nul 2>&1
"%ADB%" -s %SN% reverse tcp:8000 tcp:8000
echo    当前映射：
"%ADB%" -s %SN% reverse --list
echo.

echo [3/4] 检查电脑侧 ASR 服务 127.0.0.1:8000...
powershell -NoProfile -Command "try{$r=Invoke-WebRequest -Uri 'http://127.0.0.1:8000/health' -TimeoutSec 5 -UseBasicParsing; Write-Host ('    服务正常 ' + $r.StatusCode + '  ' + $r.Content)}catch{Write-Host '    服务没响应：先跑 run.bat（冷启动约 5 分钟）'}"
echo.

echo [4/4] 重启 App，让音频订阅重新建立...
"%ADB%" -s %SN% shell am force-stop com.app.glassesApp
"%ADB%" -s %SN% shell monkey -p com.app.glassesApp -c android.intent.category.LAUNCHER 1 >nul 2>&1
echo    已重启 App。
echo.

echo 完成。手机主界面点“添加/连接”连上眼镜，进翻译页说话即可。

:end
echo.
pause
