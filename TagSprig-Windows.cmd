@echo off
setlocal EnableExtensions DisableDelayedExpansion
cd /d "%~dp0" || exit /b 1
call "%~dp0tools\windows-env.cmd" || exit /b 1
set "APP_DIR=%CD%\windows\build\TagSprig-Windows"
if exist "%APP_DIR%\TagSprig.exe" goto launch
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0windows\Build.ps1"
if errorlevel 1 goto failed
if not exist "%APP_DIR%\TagSprig.exe" goto failed

:launch
start "" /d "%APP_DIR%" "%APP_DIR%\TagSprig.exe"
exit /b %ERRORLEVEL%

:failed
echo TagSprig build failed. Check the messages above. 1>&2
pause
exit /b 1
