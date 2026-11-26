@echo off
chcp 65001 >nul
echo ========================================
echo  FunASR Diarization Service
echo ========================================
echo.
echo Starting service...
echo Host and port are configured by server\.env or K1_SERVER_* variables.
echo.
if not defined K1_PYTHON set "K1_PYTHON=python"
"%K1_PYTHON%" "%~dp0main.py"
pause