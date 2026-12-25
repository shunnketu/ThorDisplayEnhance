package com.example.letterboxboot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.IBinder;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/** 前台服务：全屏叠加透明纸纹，不拦截触摸、不抢焦点；支持 Thor 双屏。 */
public class OverlayService extends Service {
    public static final String ACTION_UPDATE = "com.example.letterboxboot.UPDATE";
    private static final String CHANNEL_ID = "papereye_overlay";

    private final List<WindowManager> windowManagers = new ArrayList<>();
    private final List<PaperOverlayView> views = new ArrayList<>();
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;

    // 当前生效配置：由主进程写入 overlay_cfg.txt，服务每次启动/收到更新都重新读取
    // （本服务在独立进程 :overlay，跨进程 SharedPreferences 有缓存，不能直接用）
    private String curStyle = "fine";
    private int curIntensity = Prefs.DEFAULT_INTENSITY;
    private boolean curSecond = false;

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundCompat();
        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        loadConfig();
        addAllOverlays();
        // 兜底：确保常驻看门狗在运行（幂等，重复调用无害）
        DaemonManager.startWatchdog(this);
        displayListener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int displayId) { rebuild(); }
            @Override public void onDisplayRemoved(int displayId) { rebuild(); }
            @Override public void onDisplayChanged(int displayId) { }
        };
        if (displayManager != null) displayManager.registerDisplayListener(displayListener, null);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean secondBefore = curSecond;
        loadConfig();
        if (secondBefore != curSecond) addAllOverlays();
        else applySettings();
        return START_STICKY;
    }

    /** 从配置文件读取最新样式/强度/副屏开关；文件缺失时退回本进程偏好。 */
    private void loadConfig() {
        String[] cfg = Prefs.readCfg(this);
        if (cfg != null && cfg.length >= 3) {
            curStyle = cfg[0];
            try { curIntensity = Integer.parseInt(cfg[1]); } catch (Exception ignored) {}
            curSecond = "1".equals(cfg[2]);
        } else {
            curStyle = Prefs.style(this);
            curIntensity = Prefs.intensity(this);
            curSecond = Prefs.secondScreen(this);
        }
    }

    private void startForegroundCompat() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "纸质护眼", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("纸纹覆盖层运行中");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            n = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("纸质护眼运行中")
                    .setContentText("点击返回设置")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .build();
        } else {
            n = new Notification.Builder(this)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("纸质护眼运行中")
                    .setContentText("点击返回设置")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .build();
        }
        startForeground(1001, n);
    }

    private WindowManager.LayoutParams makeParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        return lp;
    }

    private void addOverlayFor(WindowManager wm) {
        PaperOverlayView v = new PaperOverlayView(this);
        try {
            wm.addView(v, makeParams());
            windowManagers.add(wm);
            views.add(v);
        } catch (Exception ignored) {}
    }

    private void addAllOverlays() {
        clearOverlays();
        WindowManager main = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (main != null) addOverlayFor(main);

        if (curSecond && displayManager != null) {
            for (Display d : displayManager.getDisplays()) {
                if (d.getDisplayId() != Display.DEFAULT_DISPLAY) {
                    try {
                        Context displayCtx = createDisplayContext(d);
                        WindowManager dwm = (WindowManager) displayCtx.getSystemService(WINDOW_SERVICE);
                        if (dwm != null) addOverlayFor(dwm);
                    } catch (Exception ignored) {}
                }
            }
        }
        applySettings();
    }

    private void rebuild() { addAllOverlays(); }

    private void clearOverlays() {
        for (int i = 0; i < views.size(); i++) {
            try { windowManagers.get(i).removeView(views.get(i)); } catch (Exception ignored) {}
        }
        views.clear();
        windowManagers.clear();
    }

    private void applySettings() {
        for (PaperOverlayView v : views) {
            v.setStyle(curStyle);
            v.setIntensity(curIntensity);
        }
    }

    @Override
    public void onDestroy() {
        if (displayManager != null && displayListener != null) {
            displayManager.unregisterDisplayListener(displayListener);
        }
        clearOverlays();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
