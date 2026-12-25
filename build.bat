@echo off
setlocal
set JAVA_HOME=C:\Users\shunnketu\.workbuddy\jdk17\jdk-17.0.2
set ANDROID_HOME=C:\Users\shunnketu\.workbuddy\android-sdk
set ANDROID_SDK_ROOT=C:\Users\shunnketu\.workbuddy\android-sdk
set PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%

cd /d C:\Users\shunnketu\WorkBuddy\2026-12-04-13-07-00\letterbox-boot
echo === 开始编译 APK ===
C:\Users\shunnketu\.workbuddy\gradle\gradle-7.6.4\bin\gradle.bat assembleDebug --no-daemon
echo === 编译完成 ===
endlocal
