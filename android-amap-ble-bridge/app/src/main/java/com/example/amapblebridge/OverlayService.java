package com.example.amapblebridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

public final class OverlayService extends Service {
    private static final String CHANNEL = "traffic_overlay";
    private static final String STOP = "stop_overlay";
    private static OverlayService running;
    private static boolean fullScreenVisible;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private SignalPanel panel;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!Settings.canDrawOverlays(OverlayService.this)) {
                stopSelf();
                return;
            }
            if (panel != null) {
                panel.setVisibility(fullScreenVisible ? View.GONE : View.VISIBLE);
                if (!fullScreenVisible) panel.render();
            }
            handler.postDelayed(this, 250);
        }
    };

    static boolean isRunning() {
        return running != null;
    }

    static void setFullScreenVisible(boolean visible) {
        fullScreenVisible = visible;
        if (running != null && running.panel != null) {
            running.panel.setVisibility(visible ? View.GONE : View.VISIBLE);
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        LiveSignals.acquire(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1002, notification());
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (panel != null) return START_NOT_STICKY;

        windows = getSystemService(WindowManager.class);
        SignalPanel floating = new SignalPanel(this, SignalPanel.Size.OVERLAY);
        floating.setElevation(SignalPanel.dp(this, 8));
        floating.setTooltipText("点击全屏显示");
        floating.setOnClickListener(view -> startActivity(new Intent(this, SignalScreenActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                SignalPanel.dp(this, 230), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.END;
        params.x = SignalPanel.dp(this, 12);
        params.y = SignalPanel.dp(this, 12);
        try {
            windows.addView(floating, params);
            panel = floating;
            refresh.run();
        } catch (WindowManager.BadTokenException | SecurityException e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL, "信号灯悬浮窗", NotificationManager.IMPORTANCE_LOW));
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, SignalScreenActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), pendingFlags);
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, OverlayService.class).setAction(STOP), pendingFlags);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("信号灯悬浮窗")
                .setContentText("点按打开全屏")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "关闭悬浮窗", stop).build())
                .setOngoing(true)
                .build();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        handler.removeCallbacks(refresh);
        if (panel != null) windows.removeViewImmediate(panel);
        running = null;
        LiveSignals.release(this);
        super.onDestroy();
    }
}
