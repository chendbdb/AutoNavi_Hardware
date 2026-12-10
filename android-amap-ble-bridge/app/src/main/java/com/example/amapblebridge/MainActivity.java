package com.example.amapblebridge;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

@SuppressLint({"UnspecifiedRegisterReceiverFlag", "SetTextI18n"})
public final class MainActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 7;
    private static final int REQUEST_OVERLAY = 8;

    private TextView status;
    private TextView raw;
    private TextView deviceSettingsStatus;
    private SignalPanel panel;
    private Button overlay;
    private int idleStatus = R.string.status_idle;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            panel.render();
            updateText(status, BridgeService.currentStatus == null
                    ? getString(idleStatus) : BridgeService.currentStatus);
            updateText(deviceSettingsStatus, BridgeService.deviceSettingsStatus == null
                    ? "连接设备后同步设置" : BridgeService.deviceSettingsStatus);
            updateText(overlay, OverlayService.isRunning() ? "关闭悬浮窗" : "开启悬浮窗");
            if (raw.getVisibility() == View.VISIBLE) {
                updateText(raw, LiveSignals.raw.isEmpty() ? getString(R.string.raw_waiting) : LiveSignals.raw);
            }
            handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        styleSystemBars();
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.text_status);
        raw = findViewById(R.id.text_raw);
        deviceSettingsStatus = findViewById(R.id.text_buzzer_status);
        panel = new SignalPanel(this, SignalPanel.Size.PREVIEW);
        ((FrameLayout) findViewById(R.id.signal_preview)).addView(panel);
        SharedPreferences settings = getSharedPreferences(BridgeConfig.SETTINGS, Context.MODE_PRIVATE);
        bindSwitch(settings, R.id.switch_buzzer, BridgeConfig.BUZZER_ENABLED, true);
        bindLevel(settings, R.id.volume_level, R.id.volume_label, BridgeConfig.BUZZER_VOLUME, "蜂鸣器音量");
        bindLevel(settings, R.id.brightness_level, R.id.brightness_label,
                BridgeConfig.DISPLAY_BRIGHTNESS, "数码管亮度");
        bindSwitch(settings, R.id.switch_ten_second_beep, BridgeConfig.TEN_SECOND_BEEP, false);
        bindSwitch(settings, R.id.switch_mirror_display, BridgeConfig.MIRROR_DISPLAY, false);
        Switch mirror = findViewById(R.id.switch_mirror_display);
        RadioGroup displayType = findViewById(R.id.display_type);
        boolean direct = settings.getBoolean(BridgeConfig.DIRECT_DISPLAY, false);
        displayType.check(direct ? R.id.display_direct : R.id.display_shift_register);
        mirror.setEnabled(!direct);
        displayType.setOnCheckedChangeListener((group, id) -> {
            if (id != R.id.display_direct && id != R.id.display_shift_register) return;
            boolean useDirect = id == R.id.display_direct;
            settings.edit().putBoolean(BridgeConfig.DIRECT_DISPLAY, useDirect).apply();
            mirror.setEnabled(!useDirect);
        });
        bindSwitch(settings, R.id.switch_auto_start, BridgeConfig.AUTO_START, false);
        RadioGroup wiring = findViewById(R.id.led_wiring);
        wiring.check(settings.getBoolean(BridgeConfig.COMMON_ANODE, false)
                ? R.id.wiring_3v3 : R.id.wiring_gnd);
        wiring.setOnCheckedChangeListener((group, id) -> {
            if (id == R.id.wiring_3v3 || id == R.id.wiring_gnd) {
                settings.edit().putBoolean(BridgeConfig.COMMON_ANODE, id == R.id.wiring_3v3).apply();
            }
        });
        overlay = findViewById(R.id.button_overlay);
        overlay.setOnClickListener(view -> toggleOverlay());
        findViewById(R.id.button_fullscreen).setOnClickListener(view ->
                startActivity(new Intent(this, SignalScreenActivity.class)));
        findViewById(R.id.button_diagnostics).setOnClickListener(view -> {
            boolean show = raw.getVisibility() != View.VISIBLE;
            raw.setVisibility(show ? View.VISIBLE : View.GONE);
            ((Button) view).setText(show ? "收起广播诊断" : "查看广播诊断");
        });

        findViewById(R.id.button_start).setOnClickListener(v -> startBridge());
        findViewById(R.id.button_stop).setOnClickListener(v -> stopBridge());
        findViewById(R.id.button_flasher).setOnClickListener(v ->
                startActivity(new Intent(this, amap.trafficlight.flasher.MainActivity.class)));
        findViewById(R.id.button_red).setOnClickListener(v -> sendTest("R"));
        findViewById(R.id.button_yellow).setOnClickListener(v -> sendTest("Y"));
        findViewById(R.id.button_green).setOnClickListener(v -> sendTest("G"));
        findViewById(R.id.button_off).setOnClickListener(v -> sendTest("O"));
    }

    @Override
    protected void onStart() {
        super.onStart();
        LiveSignals.acquire(this);
        refresh.run();
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(refresh);
        LiveSignals.release(this);
        super.onStop();
    }

    private void styleSystemBars() {
        getWindow().setStatusBarColor(0xFFF2F5FA);
        getWindow().setNavigationBarColor(0xFFF2F5FA);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    private void toggleOverlay() {
        Intent service = new Intent(this, OverlayService.class);
        if (OverlayService.isRunning()) {
            stopService(service);
        } else if (Settings.canDrawOverlays(this)) {
            startForegroundService(service);
        } else {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())), REQUEST_OVERLAY);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OVERLAY) return;
        if (Settings.canDrawOverlays(this)) {
            startForegroundService(new Intent(this, OverlayService.class));
        } else {
            Toast.makeText(this, "请允许显示在其他应用上层", Toast.LENGTH_SHORT).show();
        }
    }

    private void startBridge() {
        List<String> missing = missingPermissions();
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQUEST_PERMISSIONS);
            return;
        }
        idleStatus = R.string.status_idle;
        Intent intent = new Intent(this, BridgeService.class)
                .setAction(BridgeService.ACTION_START);
        startForegroundService(intent);
    }

    private void stopBridge() {
        stopService(new Intent(this, BridgeService.class));
        idleStatus = R.string.status_stopped;
        status.setText(R.string.status_stopped);
    }

    private void sendTest(String code) {
        if (!missingPermissions().isEmpty()) {
            Toast.makeText(this, R.string.permission_start_first, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, BridgeService.class)
                .setAction(BridgeService.ACTION_TEST)
                .putExtra(BridgeConfig.EXTRA_TEST_COLOR, code);
        startForegroundService(intent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSIONS) {
            boolean denied = false;
            for (int result : grantResults) {
                denied |= result != PackageManager.PERMISSION_GRANTED;
            }
            if (denied) {
                idleStatus = R.string.status_permission_denied;
                status.setText(R.string.status_permission_denied);
            } else {
                startBridge();
            }
        }
    }

    private List<String> missingPermissions() {
        List<String> list = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            addIfMissing(list, Manifest.permission.BLUETOOTH_SCAN);
            addIfMissing(list, Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            addIfMissing(list, Manifest.permission.ACCESS_COARSE_LOCATION);
            addIfMissing(list, Manifest.permission.ACCESS_FINE_LOCATION);
        }
        return list;
    }

    private void addIfMissing(List<String> list, String permission) {
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            list.add(permission);
        }
    }

    private static void updateText(TextView view, String value) {
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    private void bindLevel(SharedPreferences settings, int controlId, int labelId, String key, String title) {
        SeekBar control = findViewById(controlId);
        TextView label = findViewById(labelId);
        control.setMax(BridgeConfig.MAX_LEVEL);
        control.setKeyProgressIncrement(5);
        control.setProgress(BridgeConfig.level(settings, key));
        label.setText(title + " " + control.getProgress() + "%");
        Runnable save = () -> settings.edit().putInt(key, control.getProgress()).apply();
        control.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                label.setText(title + " " + value + "%");
                if (fromUser) {
                    handler.removeCallbacks(save);
                    handler.postDelayed(save, 250);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {}

            @Override public void onStopTrackingTouch(SeekBar bar) {
                handler.removeCallbacks(save);
                save.run();
            }
        });
    }

    private void bindSwitch(SharedPreferences settings, int id, String key, boolean fallback) {
        Switch control = findViewById(id);
        control.setChecked(settings.getBoolean(key, fallback));
        control.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(key, checked).apply());
    }
}
