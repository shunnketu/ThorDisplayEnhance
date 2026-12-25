package com.example.letterboxboot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

/** 开机自启：恢复信箱宽度（Shizuku）+ 纸质护眼悬浮窗。 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "LetterboxBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)) {
            Log.i(TAG, "收到开机广播: " + action);
            boolean manual = Prefs.enabled(context);
            boolean follow = Prefs.followNight(context);
            int sysNight = Settings.Secure.getInt(context.getContentResolver(), "night_display_activated", 0);
            boolean want = manual || (follow && sysNight == 1);
            // 1. 立即恢复纸质护眼（不依赖 Shizuku，趁开机广播豁免窗口启动前台服务）
            if (Prefs.autostart(context) && want) {
                try {
                    Intent i = new Intent(context, OverlayService.class);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(i);
                    } else {
                        context.startService(i);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "无法启动纸纹服务", e);
                }
            }
            // 2. 延迟等待 Shizuku 就绪：恢复信箱宽度 + 启动常驻看门狗
            new Thread(() -> {
                try {
                    Thread.sleep(8000);
                } catch (InterruptedException ignored) {
                }
                LetterboxHelper.applyLetterbox(context);
                // 等待 Shizuku 自动恢复（受信任 WLAN 启动），最多再等 40 秒
                for (int i = 0; i < 8; i++) {
                    if (manual || follow) {
                        if (DaemonManager.startWatchdog(context)) break;
                    } else {
                        break;
                    }
                    try { Thread.sleep(5000); } catch (InterruptedException ignored) {}
                }
            }).start();
        }
    }
}
