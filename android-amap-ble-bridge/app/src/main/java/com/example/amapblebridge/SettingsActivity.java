package com.example.amapblebridge;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public final class SettingsActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView deviceStatus;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            String status = BridgeService.deviceSettingsStatus;
            if (status == null) status = getString(R.string.device_settings_waiting);
            if (!TextUtils.equals(deviceStatus.getText(), status)) deviceStatus.setText(status);
            handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        setContentView(R.layout.activity_settings);
        findViewById(R.id.button_back).setOnClickListener(v -> finish());
        deviceStatus = findViewById(R.id.text_buzzer_status);

        SharedPreferences settings = getSharedPreferences(BridgeConfig.SETTINGS, MODE_PRIVATE);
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
    }

    @Override
    protected void onStart() {
        super.onStart();
        refresh.run();
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(refresh);
        super.onStop();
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
