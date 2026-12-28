@echo off
cd /d "%~dp0"
echo Test Minecraft: core + Create/Aeronautics addon (first start takes a few minutes)
echo Every run gets its own log in logs\run_client_DATE_TIME.log, the latest one is also in run_client.log
if not exist logs mkdir logs
powershell -NoProfile -ExecutionPolicy Bypass -Command "$f = 'logs\run_client_' + (Get-Date -Format 'yyyy-MM-dd_HH-mm-ss') + '.log'; & .\gradlew.bat :addon:runClient --console=plain 2>&1 | Tee-Object -FilePath $f | Tee-Object -FilePath run_client.log"
pause
