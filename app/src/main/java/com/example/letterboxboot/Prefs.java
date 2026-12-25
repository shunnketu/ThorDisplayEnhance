package com.example.letterboxboot;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** 配置持久化。主界面写偏好；同时同步一份纯文本配置供独立进程的 OverlayService 读取。 */
public final class Prefs {
    private static final String NAME = "papereye_prefs";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_INTENSITY = "intensity";   // 0..100 纸纹强度
    public static final String KEY_WARMTH = "warmth";         // 0..100 暖色程度（仅记忆，实际色温在系统设置里）
    public static final String KEY_STYLE = "style";           // fine / fiber / grain
    public static final String KEY_AUTOSTART = "autostart";
    public static final String KEY_SECOND_SCREEN = "second_screen";
    public static final String KEY_FOLLOW_NIGHT = "follow_night";
    public static final String KEY_BOOKMARK_KEY = "bookmark_key";   // 默认 L1
    public static final String KEY_PAGE_KEYS = "page_keys";         // L2 上一页 / R2 下一页
    public static final String KEY_PAGE_SCROLL = "page_scroll";     // 翻页幅度 px

    public static final int DEFAULT_INTENSITY = 42;
    public static final int DEFAULT_WARMTH = 50;

    private static final String CFG_NAME = "overlay_cfg.txt";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) { return sp(c).getBoolean(KEY_ENABLED, false); }
    public static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean(KEY_ENABLED, v).apply(); }

    public static int intensity(Context c) { return sp(c).getInt(KEY_INTENSITY, DEFAULT_INTENSITY); }
    public static void setIntensity(Context c, int v) {
        sp(c).edit().putInt(KEY_INTENSITY, v).apply();
        writeCfg(c);
    }

    public static int warmth(Context c) { return sp(c).getInt(KEY_WARMTH, DEFAULT_WARMTH); }
    public static void setWarmth(Context c, int v) { sp(c).edit().putInt(KEY_WARMTH, v).apply(); }

    public static String style(Context c) { return sp(c).getString(KEY_STYLE, "fine"); }
    public static void setStyle(Context c, String v) {
        sp(c).edit().putString(KEY_STYLE, v).apply();
        writeCfg(c);
    }

    public static boolean autostart(Context c) { return sp(c).getBoolean(KEY_AUTOSTART, true); }
    public static void setAutostart(Context c, boolean v) { sp(c).edit().putBoolean(KEY_AUTOSTART, v).apply(); }

    public static boolean secondScreen(Context c) { return sp(c).getBoolean(KEY_SECOND_SCREEN, false); }
    public static void setSecondScreen(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_SECOND_SCREEN, v).apply();
        writeCfg(c);
    }

    public static boolean followNight(Context c) { return sp(c).getBoolean(KEY_FOLLOW_NIGHT, true); }
    public static void setFollowNight(Context c, boolean v) { sp(c).edit().putBoolean(KEY_FOLLOW_NIGHT, v).apply(); }

    public static int bookmarkKey(Context c) { return sp(c).getInt(KEY_BOOKMARK_KEY, KeyEvent.KEYCODE_BUTTON_L1); }
    public static void setBookmarkKey(Context c, int v) { sp(c).edit().putInt(KEY_BOOKMARK_KEY, v).apply(); }

    public static boolean pageKeys(Context c) { return sp(c).getBoolean(KEY_PAGE_KEYS, true); }
    public static void setPageKeys(Context c, boolean v) { sp(c).edit().putBoolean(KEY_PAGE_KEYS, v).apply(); }

    /** 翻页幅度（px），限制 10-300，默认 60（约一行）。 */
    public static int pageScroll(Context c) {
        return Math.max(10, Math.min(300, sp(c).getInt(KEY_PAGE_SCROLL, 60)));
    }

    public static void setPageScroll(Context c, int v) {
        sp(c).edit().putInt(KEY_PAGE_SCROLL, Math.max(10, Math.min(300, v))).apply();
    }

    /**
     * 把与纸纹渲染相关的配置写入 files/overlay_cfg.txt（原子替换）。
     * 独立进程 :overlay 的 SharedPreferences 有进程内缓存、感知不到主进程写入，
     * 故通过该文件传递，服务每次启动/更新都会重新读取。
     */
    private static void writeCfg(Context c) {
        try {
            File dir = c.getApplicationContext().getFilesDir();
            File tmp = new File(dir, CFG_NAME + ".tmp");
            File dst = new File(dir, CFG_NAME);
            String s = "style=" + style(c)
                    + "\nintensity=" + intensity(c)
                    + "\nsecond=" + (secondScreen(c) ? "1" : "0") + "\n";
            byte[] data = s.getBytes("UTF-8");
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(data);
            fo.flush();
            fo.close();
            if (!tmp.renameTo(dst)) {
                FileOutputStream fo2 = new FileOutputStream(dst);
                fo2.write(data);
                fo2.close();
                tmp.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 供 OverlayService 读取最新配置，返回 {style, intensity, second}；文件不存在返回 null。 */
    public static String[] readCfg(Context c) {
        try {
            File f = new File(c.getApplicationContext().getFilesDir(), CFG_NAME);
            if (!f.exists()) return null;
            byte[] buf = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int off = 0, r;
            while (off < buf.length && (r = in.read(buf, off, buf.length - off)) > 0) off += r;
            in.close();
            String s = new String(buf, 0, off, "UTF-8");
            String style = "fine";
            int intensity = DEFAULT_INTENSITY;
            boolean second = false;
            for (String line : s.split("\n")) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                if ("style".equals(k)) style = v;
                else if ("intensity".equals(k)) {
                    try { intensity = Integer.parseInt(v); } catch (Exception ignored) {}
                } else if ("second".equals(k)) second = "1".equals(v);
            }
            return new String[]{style, String.valueOf(intensity), second ? "1" : "0"};
        } catch (Throwable t) {
            return null;
        }
    }
}
