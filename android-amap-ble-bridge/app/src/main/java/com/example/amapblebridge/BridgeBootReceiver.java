package com.example.amapblebridge;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

public final class BridgeBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (!context.getSharedPreferences(BridgeConfig.SETTINGS, Context.MODE_PRIVATE)
                .getBoolean(BridgeConfig.AUTO_START, false)) return;
        boolean permitted = Build.VERSION.SDK_INT >= 31
                ? granted(context, Manifest.permission.BLUETOOTH_CONNECT)
                    && granted(context, Manifest.permission.BLUETOOTH_SCAN)
                : granted(context, Manifest.permission.ACCESS_FINE_LOCATION);
        if (!permitted) return;
        try {
            context.startForegroundService(new Intent(context, BridgeService.class)
                    .setAction(BridgeService.ACTION_START));
        } catch (IllegalStateException | SecurityException e) {
            Log.w("AmapBleBridge", "开机启动桥接受系统限制", e);
        }
    }

    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
}
