package com.example.letterboxboot;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;
import android.content.pm.PackageManager;

/**
 * 通过 Shizuku 获得 shell 权限，执行 cmd window set-letterbox-style 命令。
 */
public class LetterboxHelper {
    private static final String TAG = "LetterboxBoot";
    public static final String ASPECT_RATIO = "1.05";
    private static final String COMMAND =
            "cmd window set-letterbox-style --aspectRatio " + ASPECT_RATIO;

    /**
     * 尝试通过 Shizuku 执行信箱宽度命令。
     * @return 是否执行成功
     */
    public static boolean applyLetterbox(Context context) {
        // 1. 检查 Shizuku 是否可用
        if (!Shizuku.pingBinder()) {
            Log.w(TAG, "Shizuku 服务未运行，跳过执行");
            return false;
        }

        // 2. 检查是否已授权（PERMISSION_GRANTED = 0，DENIED = -1）
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "未获得 Shizuku 授权，跳过执行");
            return false;
        }

        // 3. 通过 Shizuku 执行命令
        ShizukuRemoteProcess process = null;
        try {
            process = Shizuku.newProcess(
                    new String[]{"sh", "-c", COMMAND}, null, null);
            int exitCode = process.waitFor();
            // 读取输出
            StringBuilder out = new StringBuilder();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line).append("\n");
            }
            Log.i(TAG, "命令执行完成，exitCode=" + exitCode + "，输出=" + out);
            return exitCode == 0;
        } catch (Exception e) {
            Log.e(TAG, "执行命令失败", e);
            return false;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }
}
