@echo off
rem Called inside the wrapper or project launcher's setlocal scope.
if not exist D:\. exit /b 0
set "GRADLE_USER_HOME=D:\Android\TagSprig\Gradle"
set "ANDROID_AVD_HOME=D:\Android\TagSprig\AVD"
set "ANDROID_EMULATOR_HOME=D:\Android\TagSprig\Emulator"
set "TEMP=D:\Android\TagSprig\Temp"
set "TMP=%TEMP%"
set "TMPDIR=%TEMP%"
for %%P in ("%GRADLE_USER_HOME%" "%ANDROID_AVD_HOME%" "%ANDROID_EMULATOR_HOME%" "%TEMP%") do (
    if not exist "%%~P\." (
        mkdir "%%~P" || exit /b 1
    )
)
if exist "D:\Android\jdk-17\bin\java.exe" set "JAVA_HOME=D:\Android\jdk-17"
if exist "D:\Android\Sdk\platform-tools\adb.exe" (
    set "ANDROID_HOME=D:\Android\Sdk"
    set "ANDROID_SDK_ROOT=D:\Android\Sdk"
    set "PATH=D:\Android\Sdk\platform-tools;D:\Android\Sdk\emulator;%PATH%"
)
exit /b 0
