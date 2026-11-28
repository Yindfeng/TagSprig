@echo off
setlocal
cd /d "%~dp0" || exit /b 1
call "%~dp0tools\windows-env.cmd" || exit /b 1
if /i "%~1"=="shell" (
    powershell.exe -NoLogo -NoExit
    exit /b
)
if not "%~1"=="" if /i not "%~1"=="studio" (
    echo Usage: TagSprig.cmd [studio^|shell] 1>&2
    exit /b 2
)
rem An existing IDE instance would keep its previous environment.
tasklist /fi "imagename eq studio64.exe" /nh | find /i "studio64.exe" >nul
if not errorlevel 1 (
    echo Exit Android Studio normally, then reopen this launcher. 1>&2
    pause
    exit /b 1
)
if not defined TAGSPRIG_STUDIO_EXE if exist "D:\Android Studio\bin\studio64.exe" set "TAGSPRIG_STUDIO_EXE=D:\Android Studio\bin\studio64.exe"
if not defined TAGSPRIG_STUDIO_EXE set "TAGSPRIG_STUDIO_EXE=%ProgramFiles%\Android\Android Studio\bin\studio64.exe"
if not exist "%TAGSPRIG_STUDIO_EXE%" (
    echo Set TAGSPRIG_STUDIO_EXE to the installed studio64.exe path. 1>&2
    pause
    exit /b 1
)
start "" "%TAGSPRIG_STUDIO_EXE%" "%CD%"
