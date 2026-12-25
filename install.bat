@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo ========================================
echo   Thor 显示增强 - 覆盖安装到 AYN Thor
echo   (信箱宽度 + 纸质护眼 + 深色模式)
echo ========================================
echo.

"C:\adb\adb.exe" devices | findstr /r "device$" >nul
if errorlevel 1 (
    echo [ERROR] No device connected. Please enable USB debugging and plug in Thor.
    pause
    exit /b 1
)

echo [1/4] Installing APK (keeping data / Shizuku grant)...
"C:\adb\adb.exe" install -r "ThorDisplayEnhance.apk"
if errorlevel 1 (echo [ERROR] install failed & pause & exit /b 1)

echo [2/4] Granting overlay permission...
"C:\adb\adb.exe" shell pm grant com.example.letterboxboot android.permission.SYSTEM_ALERT_WINDOW 2>nul
"C:\adb\adb.exe" shell appops set com.example.letterboxboot SYSTEM_ALERT_WINDOW allow

echo [3/4] Granting notification + secure-settings permissions...
"C:\adb\adb.exe" shell pm grant com.example.letterboxboot android.permission.POST_NOTIFICATIONS 2>nul
"C:\adb\adb.exe" shell pm grant com.example.letterboxboot android.permission.WRITE_SECURE_SETTINGS 2>nul

echo [4/4] Launching app...
"C:\adb\adb.exe" shell am start -n com.example.letterboxboot/.MainActivity

echo.
echo Done. Enable "纸质护眼" and pick a texture; theme follows system dark mode.
pause
