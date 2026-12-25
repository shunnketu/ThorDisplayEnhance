package com.example.letterboxboot;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

/** 主界面：信箱宽度设置 + 纸质护眼纹理，界面跟随系统夜间模式。 */
public class MainActivity extends Activity {
    private static final int REQUEST_SHIZUKU = 1001;
    private static final int REQ_OVERLAY = 2001;

    private TextView tvShizukuStatus, tvPermStatus, tvIntensity, tvWarmth, tvEyeStatus, tvAccStatus, tvPageScroll;
    private Button btnShizukuPerm, btnApply, btnGrantOverlay, btnOpenEyeSettings;
    private Switch swEnable, swFollowNight, swSecond, swAutostart, swBookmark, swPageKeys;
    private SeekBar seekIntensity, seekWarmth, seekPageScroll;
    private Spinner spBookmarkKey;
    /** 最近交互过的滑条，供手柄方向键左右微调。 */
    private SeekBar focusedSeek = null;
    private RadioGroup rgStyle;
    private View permCard;
    private boolean uiLoading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvShizukuStatus = findViewById(R.id.tvShizukuStatus);
        btnShizukuPerm = findViewById(R.id.btnShizukuPerm);
        btnApply = findViewById(R.id.btnApply);
        tvPermStatus = findViewById(R.id.tvPermStatus);
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay);
        permCard = findViewById(R.id.permCard);
        swEnable = findViewById(R.id.swEnable);
        swFollowNight = findViewById(R.id.swFollowNight);
        tvEyeStatus = findViewById(R.id.tvEyeStatus);
        btnOpenEyeSettings = findViewById(R.id.btnOpenEyeSettings);
        seekIntensity = findViewById(R.id.seekIntensity);
        tvIntensity = findViewById(R.id.tvIntensity);
        seekWarmth = findViewById(R.id.seekWarmth);
        tvWarmth = findViewById(R.id.tvWarmth);
        seekPageScroll = findViewById(R.id.seekPageScroll);
        tvPageScroll = findViewById(R.id.tvPageScroll);
        rgStyle = findViewById(R.id.rgStyle);
        swSecond = findViewById(R.id.swSecond);
        swAutostart = findViewById(R.id.swAutostart);
        swBookmark = findViewById(R.id.swBookmark);
        swPageKeys = findViewById(R.id.swPageKeys);
        spBookmarkKey = findViewById(R.id.spBookmarkKey);
        tvAccStatus = findViewById(R.id.tvAccStatus);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            }
        }

        // --- 信箱宽度 ---
        btnShizukuPerm.setOnClickListener(v -> requestShizukuPermission());
        btnApply.setOnClickListener(v -> {
            boolean ok = LetterboxHelper.applyLetterbox(this);
            tvShizukuStatus.setText(ok
                    ? "执行成功！信箱宽度已设为 " + LetterboxHelper.ASPECT_RATIO
                    : "执行失败，请检查 Shizuku 是否运行并已授权");
        });

        // --- 纸质护眼 ---
        btnGrantOverlay.setOnClickListener(v -> openOverlaySettings());
        btnOpenEyeSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent("android.settings.NIGHT_DISPLAY_SETTINGS"));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS));
                } catch (Exception ignored) {}
            }
        });
        swFollowNight.setOnCheckedChangeListener((b, checked) -> {
            if (uiLoading) return;
            if (checked && !Settings.canDrawOverlays(this)) {
                setCheckedQuietly(swFollowNight, false);
                openOverlaySettings();
                return;
            }
            Prefs.setFollowNight(this, checked);
            syncDaemon();
        });
        swEnable.setOnCheckedChangeListener((b, checked) -> {
            if (uiLoading) return;
            if (checked && !Settings.canDrawOverlays(this)) {
                setCheckedQuietly(swEnable, false);
                openOverlaySettings();
                return;
            }
            Prefs.setEnabled(this, checked);
            syncDaemon();
        });
        seekIntensity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                tvIntensity.setText(progress + "%");
                if (fromUser) {
                    Prefs.setIntensity(MainActivity.this, progress);
                    notifyUpdate();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { focusedSeek = s; }
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        seekWarmth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                tvWarmth.setText(progress + "%");
                if (fromUser) applyWarmth(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { focusedSeek = s; }
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        rgStyle.setOnCheckedChangeListener((group, checkedId) -> {
            if (uiLoading) return;
            String style = "fine";
            if (checkedId == R.id.rbFiber) style = "fiber";
            else if (checkedId == R.id.rbGrain) style = "grain";
            Prefs.setStyle(this, style);
            notifyUpdate();
        });
        swSecond.setOnCheckedChangeListener((b, checked) -> {
            if (uiLoading) return;
            Prefs.setSecondScreen(this, checked);
            notifyUpdate();
        });
        swAutostart.setOnCheckedChangeListener((b, checked) -> {
            if (uiLoading) return;
            Prefs.setAutostart(this, checked);
        });

        // --- 微信读书一键书签 ---
        swBookmark.setOnCheckedChangeListener((b, checked) -> {
            if (uiLoading) return;
            setAccEnabled(checked);
        });
        swPageKeys.setOnCheckedChangeListener((b, checked) -> {
            if (uiLoading) return;
            Prefs.setPageKeys(this, checked);
        });
        String[] keyLabels = {"L1", "L2", "R1", "R2", "A", "B", "X", "Y"};
        final int[] keyCodes = {
                android.view.KeyEvent.KEYCODE_BUTTON_L1, android.view.KeyEvent.KEYCODE_BUTTON_L2,
                android.view.KeyEvent.KEYCODE_BUTTON_R1, android.view.KeyEvent.KEYCODE_BUTTON_R2,
                android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_BUTTON_B,
                android.view.KeyEvent.KEYCODE_BUTTON_X, android.view.KeyEvent.KEYCODE_BUTTON_Y};
        ArrayAdapter<String> keyAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, keyLabels);
        keyAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spBookmarkKey.setAdapter(keyAdapter);
        int curKey = Prefs.bookmarkKey(this);
        int sel = 0;
        for (int i = 0; i < keyCodes.length; i++) if (keyCodes[i] == curKey) sel = i;
        spBookmarkKey.setSelection(sel);
        spBookmarkKey.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                if (uiLoading) return;
                Prefs.setBookmarkKey(MainActivity.this, keyCodes[position]);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });

        // --- 翻页幅度滑条 ---
        seekPageScroll.setMax(300);
        seekPageScroll.setProgress(Prefs.pageScroll(this));
        tvPageScroll.setText(Prefs.pageScroll(this) + "px");
        seekPageScroll.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int v = Math.max(10, p);
                tvPageScroll.setText(v + "px");
                if (fromUser) Prefs.setPageScroll(MainActivity.this, v);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { focusedSeek = sb; }
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        // --- 滑条都支持手柄方向键左右微调：记住最近交互的滑条 ---
        android.view.View.OnFocusChangeListener focusTrack = (v, has) -> {
            if (has && v instanceof SeekBar) focusedSeek = (SeekBar) v;
        };
        seekIntensity.setOnFocusChangeListener(focusTrack);
        seekWarmth.setOnFocusChangeListener(focusTrack);
        seekPageScroll.setOnFocusChangeListener(focusTrack);

        loadPrefsUi();
        updateShizukuStatus();
    }

    private static final int REQ_NOTIF = 3001;

    /** 一键书签无障碍服务组件名（用于写入系统设置）。 */
    private static final String ACC_COMPONENT = "com.example.letterboxboot/com.example.letterboxboot.BookmarkKeyService";

    /** 当前无障碍服务是否已启用。 */
    private boolean accEnabledNow() {
        String enabled = SecureWrite.getString(this, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "");
        return enabled != null && enabled.contains(ACC_COMPONENT)
                && SecureWrite.getInt(this, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1;
    }

    /** 通过安全设置直接启用/停用一键书签无障碍服务（有 WRITE_SECURE_SETTINGS，否则回退 Shizuku）。 */
    private void setAccEnabled(boolean on) {
        new Thread(() -> {
            boolean ok;
            String cur = SecureWrite.getString(MainActivity.this, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "");
            if (on) {
                String next = (cur == null || cur.isEmpty()) ? ACC_COMPONENT
                        : (cur.contains(ACC_COMPONENT) ? cur : cur + ":" + ACC_COMPONENT);
                ok = SecureWrite.putString(MainActivity.this, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
                        && SecureWrite.putInt(MainActivity.this, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            } else {
                String next = cur == null ? "" : cur.replace(ACC_COMPONENT, "").replace("::", ":");
                while (next.startsWith(":")) next = next.substring(1);
                while (next.endsWith(":")) next = next.substring(0, next.length() - 1);
                ok = SecureWrite.putString(MainActivity.this, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            }
            final boolean okf = ok;
            runOnUiThread(() -> {
                updateAccStatus();
                if (!okf) {
                    Toast.makeText(MainActivity.this,
                            "自动开关失败，请在无障碍设置里手动启用「微信读书一键书签」", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    /** 刷新一键书签状态显示。 */
    private void updateAccStatus() {
        boolean on = accEnabledNow();
        if (tvAccStatus != null) {
            tvAccStatus.setText(on
                    ? "一键书签：已启用。微信读书阅读页按「" + labelForKey(Prefs.bookmarkKey(this)) + "」即可加书签"
                    : "一键书签：未启用");
        }
        if (swBookmark != null && swBookmark.isChecked() != on) setCheckedQuietly(swBookmark, on);
    }

    private static String labelForKey(int code) {
        switch (code) {
            case android.view.KeyEvent.KEYCODE_BUTTON_L1: return "L1";
            case android.view.KeyEvent.KEYCODE_BUTTON_L2: return "L2";
            case android.view.KeyEvent.KEYCODE_BUTTON_R1: return "R1";
            case android.view.KeyEvent.KEYCODE_BUTTON_R2: return "R2";
            case android.view.KeyEvent.KEYCODE_BUTTON_A: return "A";
            case android.view.KeyEvent.KEYCODE_BUTTON_B: return "B";
            case android.view.KeyEvent.KEYCODE_BUTTON_X: return "X";
            case android.view.KeyEvent.KEYCODE_BUTTON_Y: return "Y";
            default: return "L1";
        }
    }

    private void setCheckedQuietly(Switch sw, boolean v) {
        uiLoading = true;
        sw.setChecked(v);
        uiLoading = false;
    }

    private void openOverlaySettings() {
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivityForResult(i, REQ_OVERLAY);
    }

    private void loadPrefsUi() {
        uiLoading = true;
        seekIntensity.setMax(100);
        int intensity = Prefs.intensity(this);
        seekIntensity.setProgress(intensity);
        tvIntensity.setText(intensity + "%");
        seekWarmth.setMax(100);
        refreshWarmthUi();
        String style = Prefs.style(this);
        if ("fiber".equals(style)) rgStyle.check(R.id.rbFiber);
        else if ("grain".equals(style)) rgStyle.check(R.id.rbGrain);
        else rgStyle.check(R.id.rbFine);
        swAutostart.setChecked(Prefs.autostart(this));
        swSecond.setChecked(Prefs.secondScreen(this));
        swPageKeys.setChecked(Prefs.pageKeys(this));
        swFollowNight.setChecked(Prefs.followNight(this) && Settings.canDrawOverlays(this));
        swEnable.setChecked(Prefs.enabled(this) && Settings.canDrawOverlays(this));
        uiLoading = false;
        refreshOverlayPerm();
        updateAccStatus();
    }

    /** 依据「手动常驻」与「跟随系统护眼」两个开关对齐服务与看门狗状态。 */
    private void syncDaemon() {
        boolean manual = Prefs.enabled(this);
        boolean follow = Prefs.followNight(this);
        if (!manual && !follow) {
            DaemonManager.stopWatchdog(this);
            stopOverlay();
            refreshEyeStatus();
            return;
        }
        if (!Settings.canDrawOverlays(this)) return;
        int sysNight = Settings.Secure.getInt(getContentResolver(), "night_display_activated", 0);
        boolean want = manual || (follow && sysNight == 1);
        if (want) startOverlay(); else stopOverlay();
        // 启动 Shizuku 常驻看门狗（幂等），实现「清除任务后自动复活」+「跟随系统护眼」
        DaemonManager.startWatchdog(this);
        refreshEyeStatus();
    }

    private static final String KEY_NIGHT_ACTIVE = "night_display_activated";
    private static final String KEY_TEMP = "night_display_color_temperature";
    /**
     * 暖色滑条映射：实测本机系统只接受 [2500K, 4082K] 区间（4082 为系统默认，再往上写不生效）。
     * 0% = 系统默认暖色（4082K），100% = 最暖（2500K）。
     */
    private static final int TEMP_DEFAULT = 4082;
    private static final int TEMP_WARMEST = 2500;
    private ContentObserver nightObserver;

    private static int tempToProgress(int kelvin) {
        if (kelvin >= TEMP_DEFAULT) return 0;
        if (kelvin <= TEMP_WARMEST) return 100;
        return Math.round((TEMP_DEFAULT - kelvin) * 100f / (TEMP_DEFAULT - TEMP_WARMEST));
    }

    private static int progressToTemp(int progress) {
        if (progress <= 0) return TEMP_DEFAULT;
        if (progress >= 100) return TEMP_WARMEST;
        return Math.round(TEMP_DEFAULT - progress * (TEMP_DEFAULT - TEMP_WARMEST) / 100f);
    }

    /** 依据系统当前色温刷新暖色滑条显示（不触发写入）。 */
    private void refreshWarmthUi() {
        int temp = SecureWrite.getInt(this, KEY_TEMP, TEMP_DEFAULT);
        int p = tempToProgress(temp);
        if (seekWarmth != null) {
            seekWarmth.setProgress(p);
            tvWarmth.setText(p + "%");
        }
    }

    /** 把暖色滑条写入系统护眼色温（night_display_color_temperature）。 */
    private void applyWarmth(final int progress) {
        final int temp = progressToTemp(progress);
        new Thread(() -> {
            final boolean okTemp = SecureWrite.putInt(MainActivity.this, KEY_TEMP, temp);
            boolean autoOn = false;
            if (okTemp) {
                int sys = SecureWrite.getInt(MainActivity.this, KEY_NIGHT_ACTIVE, 0);
                if (sys != 1) {
                    autoOn = SecureWrite.putInt(MainActivity.this, KEY_NIGHT_ACTIVE, 1);
                }
            }
            final boolean ok = okTemp, enabledNow = autoOn;
            runOnUiThread(() -> {
                if (!ok) {
                    Toast.makeText(MainActivity.this, "调整暖色失败：需要 Shizuku 正在运行并已授权", Toast.LENGTH_SHORT).show();
                    refreshWarmthUi();
                    return;
                }
                if (enabledNow) {
                    Toast.makeText(MainActivity.this, "已打开系统护眼以呈现暖色", Toast.LENGTH_SHORT).show();
                }
                refreshEyeStatus();
                if (enabledNow) syncDaemon();
            });
        }).start();
    }

    private void refreshEyeStatus() {
        int on = Settings.Secure.getInt(getContentResolver(), KEY_NIGHT_ACTIVE, 0);
        boolean paper = overlayWanted();
        String text = "系统护眼：" + (on == 1 ? "已开启" : "已关闭")
                + "　｜　纸纹：" + (paper ? "生效中" : "未生效");
        if (tvEyeStatus != null) tvEyeStatus.setText(text);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nightObserver != null) {
            try { getContentResolver().unregisterContentObserver(nightObserver); } catch (Exception ignored) {}
            nightObserver = null;
        }
    }

    private void refreshOverlayPerm() {
        boolean ok = Settings.canDrawOverlays(this);
        tvPermStatus.setText(ok ? "悬浮窗权限已开启" : "悬浮窗权限未开启");
        permCard.setVisibility(ok ? View.GONE : View.VISIBLE);
    }

    private void startOverlay() {
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private void stopOverlay() {
        stopService(new Intent(this, OverlayService.class));
    }

    private boolean overlayWanted() {
        boolean manual = Prefs.enabled(this);
        boolean follow = Prefs.followNight(this);
        int sysNight = Settings.Secure.getInt(getContentResolver(), "night_display_activated", 0);
        return manual || (follow && sysNight == 1);
    }

    private void notifyUpdate() {
        if (overlayWanted()) {
            Intent i = new Intent(this, OverlayService.class);
            i.setAction(OverlayService.ACTION_UPDATE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
            else startService(i);
        }
    }

    // --- Shizuku 逻辑（沿用原实现）---
    private void requestShizukuPermission() {
        if (!Shizuku.pingBinder()) {
            tvShizukuStatus.setText("Shizuku 服务未运行！\n请先打开 Shizuku 应用并启动服务（或连接受信任 Wi-Fi 自动启动）");
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(REQUEST_SHIZUKU);
        } else {
            tvShizukuStatus.setText("已获得 Shizuku 授权，可点击「立即应用」");
            btnApply.setEnabled(true);
        }
    }

    private long lastKeyAdjust = 0;

    /** 手柄/键盘方向键左右微调滑条：在按键分发最前端拦截，并对自动连发去抖（200ms 内只算一次）。 */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                    || keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastKeyAdjust < 200) return true; // 吞掉自动连发，保证单次按下只动一格
                lastKeyAdjust = now;
                SeekBar sb = focusedSeek != null ? focusedSeek : seekPageScroll;
                if (sb != null) {
                    int np = sb.getProgress()
                            + (keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                    np = Math.max(0, Math.min(sb.getMax(), np));
                    if (sb == seekIntensity) {
                        Prefs.setIntensity(this, np);
                        notifyUpdate();
                    } else if (sb == seekWarmth) {
                        applyWarmth(np);
                    } else if (sb == seekPageScroll) {
                        Prefs.setPageScroll(this, Math.max(10, np));
                    }
                    sb.setProgress(np);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void updateShizukuStatus() {
        if (!Shizuku.pingBinder()) {
            tvShizukuStatus.setText("Shizuku 未运行\n（重启后需连接受信任 Wi-Fi 自动启动，或手动打开 Shizuku 启动）");
            btnApply.setEnabled(false);
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            tvShizukuStatus.setText("Shizuku 已运行，但本应用未授权\n请点击「申请 Shizuku 授权」");
            btnApply.setEnabled(false);
            return;
        }
        tvShizukuStatus.setText("Shizuku 已运行且已授权\n可点击「立即应用」");
        btnApply.setEnabled(true);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_SHIZUKU) updateShizukuStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            refreshOverlayPerm();
            if (Settings.canDrawOverlays(this)) syncDaemon();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateShizukuStatus();
        refreshOverlayPerm();
        refreshEyeStatus();
        refreshWarmthUi();
        updateAccStatus();
        if (nightObserver == null) {
            nightObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override public void onChange(boolean selfChange) { refreshEyeStatus(); }
            };
            try {
                getContentResolver().registerContentObserver(
                        Settings.Secure.getUriFor(KEY_NIGHT_ACTIVE), false, nightObserver);
            } catch (Exception ignored) {}
        }
        // 若开关状态要求守护但看门狗因故不在，自愈拉起（不打断用户，静默对齐）
        if (Prefs.enabled(this) || Prefs.followNight(this)) {
            new Thread(() -> DaemonManager.startWatchdog(MainActivity.this)).start();
        }
    }
}
