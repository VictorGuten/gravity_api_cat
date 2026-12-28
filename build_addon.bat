@echo off
chcp 65001 >nul
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build_mod.ps1" -Target addon
set BUILD_CODE=%ERRORLEVEL%
pause
exit /b %BUILD_CODE%
