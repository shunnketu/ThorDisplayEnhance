package com.example.letterboxboot;

import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/**
 * 通过 Shizuku 启动一个完全脱离会话的独立 shell 看门狗进程（setsid + PPID=1）。
 * 关键点：不能用 Shizuku.newProcess 直接常驻，因为 APP 被 force-stop 时
 * Shizuku 会连带杀掉它创建的子进程；必须 setsid 脱离，挂到 init 下才能真正独立。
 * 看门狗周期性检测 :overlay 服务，一旦被「清除任务」杀掉就用 am 拉起。
 */
public final class DaemonManager {
    private static final String TAG = "PaperEyeDaemon";
    private static final String KEEP_ALIVE_KEY = "papereye_keep_alive";
    private static final String FOLLOW_NIGHT_KEY = "papereye_follow_night";
    private static final String WD_PATH = "/data/local/tmp/papereye_wd.sh";

    /**
     * 常驻看门狗：
     * want = 手动常驻(keep_alive) OR (跟随系统护眼(follow_night) AND 系统护眼已开(night_display_activated))
     * 状态切换时用 dumpsys ServiceRecord 精确对齐（服务停后进程可能残留，pidof 不可靠）；
     * 稳态时 want=1 只用 pidof 轻量检测是否被强杀，避免每秒 dumpsys 的持续开销。
     */
    private static final String WD_SCRIPT =
            "#!/system/bin/sh\n" +
            "last=\"\"\n" +
            "while true; do\n" +
            "  man=\"$(settings get global " + KEEP_ALIVE_KEY + ")\"\n" +
            "  fwn=\"$(settings get global " + FOLLOW_NIGHT_KEY + ")\"\n" +
            "  sys=\"$(settings get secure night_display_activated)\"\n" +
            "  want=0\n" +
            "  if [ \"$man\" = \"1\" ]; then want=1; fi\n" +
            "  if [ \"$fwn\" = \"1\" ] && [ \"$sys\" = \"1\" ]; then want=1; fi\n" +
            "  if [ \"$want\" != \"$last\" ]; then\n" +
            "    svc=\"$(dumpsys activity services com.example.letterboxboot 2>/dev/null | grep -c \"ServiceRecord.*OverlayService\")\"\n" +
            "    if [ \"$want\" = \"1\" ] && [ \"$svc\" = \"0\" ]; then\n" +
            "      am start-foreground-service -n com.example.letterboxboot/.OverlayService >/dev/null 2>&1\n" +
            "    elif [ \"$want\" = \"0\" ] && [ \"$svc\" != \"0\" ]; then\n" +
            "      am stopservice -n com.example.letterboxboot/.OverlayService >/dev/null 2>&1\n" +
            "    fi\n" +
            "    last=\"$want\"\n" +
            "  elif [ \"$want\" = \"1\" ]; then\n" +
            "    if ! pidof com.example.letterboxboot:overlay >/dev/null 2>&1; then\n" +
            "      am start-foreground-service -n com.example.letterboxboot/.OverlayService >/dev/null 2>&1\n" +
            "    fi\n" +
            "  fi\n" +
            "  sleep 1\n" +
            "done\n";

    private DaemonManager() {}

    private static boolean shizukuReady() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 以 shell 权限执行一条命令，返回是否 exitCode==0。 */
    public static boolean runShell(String cmd) {
        if (!shizukuReady()) return false;
        ShizukuRemoteProcess p = null;
        try {
            p = Shizuku.newProcess(new String[]{"sh", "-c", cmd}, null, null);
            int code = p.waitFor();
            Log.i(TAG, "runShell exit=" + code + " cmd=" + cmd);
            return code == 0;
        } catch (Throwable e) {
            Log.w(TAG, "runShell failed", e);
            return false;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) {}
        }
    }

    /** 把 APP 偏好同步到全局设置键，供脱离进程的 shell 看门狗读取。 */
    public static void syncFlags(Context context) {
        runShell("settings put global " + KEEP_ALIVE_KEY + " " + (Prefs.enabled(context) ? "1" : "0"));
        runShell("settings put global " + FOLLOW_NIGHT_KEY + " " + (Prefs.followNight(context) ? "1" : "0"));
    }

    /** 启动常驻看门狗（幂等）。*/
    public static boolean startWatchdog(Context context) {
        if (!shizukuReady()) {
            Log.w(TAG, "Shizuku 未就绪，无法启动看门狗");
            return false;
        }
        // 加入 Doze 白名单，降低系统休眠时被清理的概率
        runShell("cmd deviceidle whitelist +com.example.letterboxboot");
        syncFlags(context);

        // 原子写入看门狗脚本：先写临时文件再 mv，避免重写正在执行的脚本
        String writeCmd = "printf '%s' '" + WD_SCRIPT.replace("'", "'\\''") + "' > " + WD_PATH + ".tmp"
                + " && chmod 755 " + WD_PATH + ".tmp && mv -f " + WD_PATH + ".tmp " + WD_PATH;
        if (!runShell(writeCmd)) {
            Log.e(TAG, "写入看门狗脚本失败");
            return false;
        }

        // 清理旧实例再启动，确保运行的是最新脚本（不依赖 pgrep 判断，避免误判）
        runShell("pkill -f '[p]apereye_wd.sh' >/dev/null 2>&1");

        // setsid 脱离会话：父进程变为 init(1)，APP 被 force-stop 时不会被连带清理
        String startCmd = "setsid sh " + WD_PATH + " >/dev/null 2>&1 < /dev/null &";
        boolean ok = runShell(startCmd);
        Log.i(TAG, "看门狗启动=" + ok);
        return ok;
    }

    /** 同步看门狗开关标记（手动常驻 + 跟随系统护眼）。 */
    public static void setKeepAlive(Context context, boolean on) {
        syncFlags(context);
    }

    public static void setFollowNight(Context context, boolean on) {
        syncFlags(context);
    }

    /** 停止常驻看门狗（两个开关都关闭时调用）。 */
    public static void stopWatchdog(Context context) {
        syncFlags(context);
        runShell("pkill -f '[p]apereye_wd.sh'");
    }

    /** 守护当前是否在运行。 */
    public static boolean isWatchdogRunning() {
        return runShell("pgrep -f '[p]apereye_wd.sh' >/dev/null 2>&1");
    }
}
