package com.example.letterboxboot;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Point;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * 微信读书一键书签（无障碍服务，仅手柄按键触发）。
 * 前台为微信读书时拦截 Thor 手柄按键：
 *   书签键（默认 L1）＝自动执行「点屏幕左边缘唤出菜单 → 更多 → 添加/移除书签 → 收起」；
 *   翻页键（扳机按到底：L2 上一页 / R2 下一页）＝上下滑动手势（对应「上下滚动」翻页方式）；
 *   R1 吞掉不响应（避免落回微信读书把菜单弹开）。
 * 书签为「开关式」：当前页无书签则添加，已有书签则移除（同一按键、同一操作）。
 */
public class BookmarkKeyService extends AccessibilityService {
    private static final String TAG = "PaperEyeKeys";
    private static final String WEREAD = "com.tencent.weread";

    private volatile boolean busy = false;
    /** 长按翻页节流间隔（软件定时连发，不依赖系统按键重复）。 */
    private static final long TURN_INTERVAL = 250;
    private volatile long lastTurn = 0;
    /** 软件连发状态：按住翻页键时由计时器驱动持续翻页。 */
    private final android.os.Handler turnHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile boolean turnHeld = false;
    private volatile boolean turnNext = true;
    private final Runnable turnRunner = new Runnable() {
        @Override
        public void run() {
            if (!turnHeld) return;
            if (busy) { // 书签宏执行中暂停一拍，宏结束后若仍按住则继续
                turnHandler.postDelayed(this, TURN_INTERVAL);
                return;
            }
            turnPage(turnNext);
            turnHandler.postDelayed(this, TURN_INTERVAL);
        }
    };

    /** 开始/停止软件连发。 */
    private void setTurnHeld(boolean held, boolean next) {
        turnHandler.removeCallbacks(turnRunner);
        turnHeld = held;
        turnNext = next;
        if (held) {
            Log.i(TAG, "翻页按下，启动连发 next=" + next);
            wakeUp();
            turnPage(next);
            turnHandler.postDelayed(turnRunner, TURN_INTERVAL);
        } else {
            Log.i(TAG, "翻页松开，停止连发");
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        Log.i(TAG, "一键书签服务已连接");
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        turnHandler.removeCallbacks(turnRunner);
        turnHeld = false;
        return super.onUnbind(intent);
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (!isWereadForeground()) return false;
        int code = event.getKeyCode();
        if (busy) return true;
        // 书签键：仅单次按下触发（长按不重复）
        if (code == Prefs.bookmarkKey(this)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                Log.i(TAG, "书签键触发: " + code);
                toggleBookmark();
            }
            return true;
        }
        // 翻页键：按下即开始软件连发（长按持续翻页），松手停止
        if (Prefs.pageKeys(this)) {
            boolean next = code == KeyEvent.KEYCODE_BUTTON_R2;
            boolean prev = code == KeyEvent.KEYCODE_BUTTON_L2;
            if (next || prev) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) setTurnHeld(true, next);
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    setTurnHeld(false, false);
                }
                return true;
            }
        }
        // R1 无功能但照样吞掉，避免落回微信读书造成菜单弹开
        if (code == KeyEvent.KEYCODE_BUTTON_R1) return true;
        return false;
    }

    // ---------------- 书签开关宏 ----------------

    /**
     * 全屏阅读页 → 点中央唤出菜单 → 右上角「更多」→ 弹层里的「添加书签/移除书签」→ 收起。
     * 与微信读书现有交互完全一致，只是把整条路径做成一次触发。
     */
    private void toggleBookmark() {
        if (busy) return;
        busy = true;
        Log.i(TAG, "宏开始");
        new Thread(() -> {
            try {
                wakeUp();
                // 0. 干净化：先确保回到全屏阅读状态（有弹层点外收，有菜单点中央收，并确认收好）
                if (sheetOpen()) {
                    shellTap(0.5f, 0.30f);
                    waitGone(this::sheetOpen, 1500);
                }
                if (menuOpen()) {
                    shellTap(0.5f, 0.5f);
                    waitGone(this::menuOpen, 1500);
                }
                // 1. 点屏幕左边缘空白区唤出菜单（正文中间可能有脚注/链接等可点击内容，
                //    边缘留白不会被拦截；点一次后轮询等待，确认没开才补点）
                boolean opened = false;
                for (int i = 0; i < 3 && !opened; i++) {
                    shellTap(0.03f, 0.5f);
                    opened = waitTextSettled(this::menuOpen, 1200, 400);
                }
                if (!opened) {
                    Log.i(TAG, "菜单未能打开，中止");
                    return;
                }
                // 2. 打开「更多」弹层：优先按节点文本点击（位置无关），失败再坐标兜底
                boolean sheet = false;
                for (int i = 0; i < 2 && !sheet; i++) {
                    if (!clickByText("更多", 2)) shellTap(0.98f, 0.083f);
                    sheet = waitTextSettled(this::sheetOpen, 1200, 400);
                }
                if (!sheet) {
                    Log.i(TAG, "书签按钮未出现，复原");
                    shellTap(0.5f, 0.30f);
                    sleep(300);
                    if (menuOpen()) shellTap(0.5f, 0.5f);
                    return;
                }
                // 3. 点书签项：按当前状态找「添加书签/移除书签」节点点击（与书名长短、版式无关）
                boolean acted;
                if (hasText("移除书签")) {
                    acted = clickByText("移除书签", 3);
                } else if (hasText("删除书签")) {
                    acted = clickByText("删除书签", 3);
                } else if (hasText("取消书签")) {
                    acted = clickByText("取消书签", 3);
                } else {
                    acted = clickByText("添加书签", 3);
                }
                if (!acted) { // 兜底：按钮位置在弹层第一行第三格
                    shellTap(0.451f, 0.760f);
                }
                Log.i(TAG, "书签动作执行=" + acted);
                sleep(700);
                // 4. 收起：确认收干净，若菜单又开了就再收一次
                if (sheetOpen()) {
                    shellTap(0.5f, 0.30f);
                    waitGone(this::sheetOpen, 1500);
                }
                if (menuOpen()) {
                    shellTap(0.5f, 0.5f);
                    waitGone(this::menuOpen, 1500);
                }
                if (sheetOpen()) shellTap(0.5f, 0.30f);
                if (menuOpen()) shellTap(0.5f, 0.5f);
                Log.i(TAG, "宏完成");
            } catch (Throwable t) {
                Log.w(TAG, "宏异常", t);
            } finally {
                busy = false;
            }
        }).start();
    }

    private interface BoolCheck { boolean ok(); }

    /** 轮询等待条件为真（最多 timeoutMs），条件满足后再等 settleMs 让动画落定。 */
    private boolean waitTextSettled(BoolCheck check, long timeoutMs, long settleMs) {
        boolean ok = waitText(check, timeoutMs);
        if (ok) sleep(settleMs);
        return ok;
    }

    /** 轮询等待条件为真（最多 timeoutMs）。 */
    private boolean waitText(BoolCheck check, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (check.ok()) return true;
            sleep(150);
        }
        return check.ok();
    }

    /** 轮询等待条件为假（最多 timeoutMs）。 */
    private boolean waitGone(BoolCheck check, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (!check.ok()) return true;
            sleep(150);
        }
        return !check.ok();
    }

    private boolean menuOpen() {
        return hasText("更多") && hasText("目录");
    }

    private boolean sheetOpen() {
        return hasText("书友想法")
                || hasText("添加书签") || hasText("移除书签")
                || hasText("删除书签") || hasText("取消书签");
    }

    /** 翻页：本机微信读书为「上下滚动」翻页方式。短距离慢速拖动按设定幅度滚动（默认 60px≈一行）；带节流，支持长按持续翻页。 */
    private void turnPage(boolean next) {
        if (busy) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastTurn < TURN_INTERVAL) return;
        lastTurn = now;
        new Thread(() -> {
            try {
                Point size = screenSize();
                int cx = Math.round(size.x * 0.5f);
                int y0 = Math.round(size.y * 0.62f);
                int dy = Prefs.pageScroll(this);
                int y1 = y0;
                int y2 = next ? y0 - dy : y0 + dy;
                DaemonManager.runShell("input swipe " + cx + " " + y1 + " " + cx + " " + y2 + " 150");
            } catch (Throwable t) {
                Log.w(TAG, "翻页失败", t);
            }
        }).start();
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    /** 用 shell（Shizuku）注入点击——本机无障碍手势注入被系统拦截，shell 通道实测有效。 */
    private boolean shellTap(float fx, float fy) {
        Point size = screenSize();
        boolean ok = DaemonManager.runShell("input tap " + Math.round(size.x * fx) + " " + Math.round(size.y * fy));
        if (!ok) Log.w(TAG, "shellTap 失败: " + fx + "," + fy);
        return ok;
    }

    /** 屏幕熄灭时先唤醒。 */
    private void wakeUp() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                android.os.PowerManager.WakeLock wl = pm.newWakeLock(
                        android.os.PowerManager.FULL_WAKE_LOCK
                                | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "papereye:wake");
                wl.acquire(1500);
            }
        } catch (Throwable ignored) {
        }
        DaemonManager.runShell("input keyevent 224");
    }

    // ---------------- 工具 ----------------

    /** 微信读书是否在前台。 */
    private boolean isWereadForeground() {
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins == null) return false;
            for (AccessibilityWindowInfo w : wins) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && w.isActive()) {
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null) {
                        CharSequence pkg = root.getPackageName();
                        boolean hit = pkg != null && WEREAD.contentEquals(pkg);
                        root.recycle();
                        return hit;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private Point screenSize() {
        try {
            Display d = ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
            Point p = new Point();
            d.getRealSize(p);
            if (p.x > 0 && p.y > 0) return p;
        } catch (Throwable ignored) {
        }
        return new Point(1920, 1080);
    }

    private boolean hasText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        boolean found = root.findAccessibilityNodeInfosByText(text).size() > 0;
        root.recycle();
        return found;
    }

    /** 查找并点击指定文本的可点击节点（含 content-desc 匹配），带重试。 */
    private boolean clickByText(String text, int maxTries) {
        for (int i = 0; i < maxTries; i++) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(text);
                for (AccessibilityNodeInfo n : nodes) {
                    AccessibilityNodeInfo target = n;
                    while (target != null && !target.isClickable()) {
                        target = target.getParent();
                    }
                    if (target != null) {
                        boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        root.recycle();
                        if (ok) return true;
                    }
                }
                root.recycle();
            }
            sleep(250);
        }
        return false;
    }
}
