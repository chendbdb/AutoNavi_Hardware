package com.example.amapblebridge;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

public final class SignalScreenActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SignalPanel panel;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            panel.render();
            handler.postDelayed(this, 250);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF101A2D);
        LinearLayout content = new LinearLayout(this);
        int inset = SignalPanel.dp(this, 24);
        content.setPadding(inset, inset, inset, inset);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        panel = new SignalPanel(this, SignalPanel.Size.FULLSCREEN);
        content.addView(panel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        Button close = new Button(this);
        close.setText("退出全屏");
        close.setTextColor(0xFFFFFFFF);
        close.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF34496C));
        close.setOnClickListener(view -> finish());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        closeParams.topMargin = inset;
        content.addView(close, closeParams);
        scroll.addView(content);
        setContentView(scroll);
    }

    @Override protected void onStart() {
        super.onStart();
        LiveSignals.acquire(this);
        OverlayService.setFullScreenVisible(true);
        refresh.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(refresh);
        OverlayService.setFullScreenVisible(false);
        LiveSignals.release(this);
        super.onStop();
    }
}
