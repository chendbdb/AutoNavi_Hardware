package com.example.amapblebridge;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

@SuppressLint({"UnspecifiedRegisterReceiverFlag", "SetTextI18n"})
public final class MainActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 7;

    private TextView status;
    private TextView raw;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String state = intent.getStringExtra(BridgeConfig.EXTRA_STATE);
            if (state != null) status.setText(state);

            String value = intent.getStringExtra(BridgeConfig.EXTRA_RAW);
            if (value != null && !value.isEmpty()) raw.setText(value);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        styleSystemBars();
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.text_status);
        raw = findViewById(R.id.text_raw);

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
        IntentFilter filter = new IntentFilter(BridgeConfig.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, filter);
        }
    }

    @Override
    protected void onStop() {
        unregisterReceiver(stateReceiver);
        super.onStop();
    }

    private void styleSystemBars() {
        getWindow().setStatusBarColor(0xFF075D3C);
        getWindow().setNavigationBarColor(0xFFF3F6F4);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    private void startBridge() {
        List<String> missing = missingPermissions();
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQUEST_PERMISSIONS);
            return;
        }
        Intent intent = new Intent(this, BridgeService.class)
                .setAction(BridgeService.ACTION_START);
        startForegroundService(intent);
    }

    private void stopBridge() {
        Intent intent = new Intent(this, BridgeService.class)
                .setAction(BridgeService.ACTION_STOP);
        startService(intent);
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
}
