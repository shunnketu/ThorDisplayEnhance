package com.example.letterboxboot;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

/**
 * 写系统安全设置（如系统护眼色温 night_display_color_temperature）。
 * 优先直接写（APK 声明并有 WRITE_SECURE_SETTINGS 时可用），
 * 失败则回退到 Shizuku（shell 权限执行 settings 命令）。
 */
public final class SecureWrite {
    private static final String TAG = "PaperEyeSecure";

    private SecureWrite() {}

    /** 阻塞调用，建议在后台线程调用。 */
    public static boolean putInt(Context c, String key, int value) {
        try {
            Settings.Secure.putInt(c.getContentResolver(), key, value);
            int got = Settings.Secure.getInt(c.getContentResolver(), key, Integer.MIN_VALUE);
            if (got == value) return true;
        } catch (Throwable e) {
            Log.w(TAG, "direct putInt failed: " + key, e);
        }
        boolean ok = DaemonManager.runShell("settings put secure " + key + " " + value);
        Log.i(TAG, "shizuku putInt " + key + "=" + value + " -> " + ok);
        return ok;
    }

    public static int getInt(Context c, String key, int def) {
        try {
            return Settings.Secure.getInt(c.getContentResolver(), key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    /** 写字符串型安全设置（如 enabled_accessibility_services）。 */
    public static boolean putString(Context c, String key, String value) {
        try {
            Settings.Secure.putString(c.getContentResolver(), key, value);
            String got = Settings.Secure.getString(c.getContentResolver(), key);
            if (value == null ? got == null : value.equals(got)) return true;
        } catch (Throwable e) {
            Log.w(TAG, "direct putString failed: " + key, e);
        }
        String safe = value == null ? "''" : "'" + value.replace("'", "'\\''") + "'";
        boolean ok = DaemonManager.runShell("settings put secure " + key + " " + safe);
        Log.i(TAG, "shizuku putString " + key + " -> " + ok);
        return ok;
    }

    public static String getString(Context c, String key, String def) {
        try {
            return Settings.Secure.getString(c.getContentResolver(), key);
        } catch (Throwable t) {
            return def;
        }
    }
}
