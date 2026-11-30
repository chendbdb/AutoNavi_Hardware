package amap.minimal.ble;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.PopupWindow;

final class SettingsEntry {
    private Scan scan;

    void start(Activity owner) {
        if (scan != null) stop(scan.owner);
        if (Build.VERSION.SDK_INT >= 26) {
            scan = new Scan(owner);
            scan.handler.postDelayed(scan.poll, 500);
        }
    }

    void stop(Activity owner) {
        if (scan == null || scan.owner != owner) return;
        scan.close();
        scan = null;
    }

    // The 9.1 UI is rendered in a SurfaceView. Sample only the title and the
    // selected Other tab icon. The small samples stay in memory.
    private static final class Scan {
        private static final String[] TITLE = {
                ".....................", ".....................", "...x.x..x.....x.x.x..",
                ".....x..xx.....x.....", ".xx............x.....", ".....x..x...x....x...",
                "......x.x...x....x...", "....x.xx....x....x...", "...xxx..xx.xxxxxxxx..",
                ".....................", "....................."
        };
        private static final String[] OTHER_ICON = {
                ".....xx.....", "....xxx.....", ".xxxxxxxxx..", ".xxxxxxxxxx.",
                ".xxx...xxxx.", ".xxx....xx..", ".xxx....xx..", ".xxxx..xxxx.",
                ".xxxxxxxxx..", "...xxxxx....", "....xxx.....", "............"
        };
        private final Activity owner;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Bitmap title = Bitmap.createBitmap(84, 46, Bitmap.Config.ARGB_8888);
        private final Bitmap icon = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        private final Runnable poll = this::readPage;
        private final int surfaceId;
        private PopupWindow popup;
        private boolean closed;

        Scan(Activity owner) {
            this.owner = owner;
            surfaceId = owner.getResources().getIdentifier("ui_surface", "id", owner.getPackageName());
        }

        void close() {
            closed = true;
            handler.removeCallbacks(poll);
            show(false);
        }

        private void readPage() {
            View ui = owner.findViewById(surfaceId);
            if (!(ui instanceof SurfaceView) || ui.getWidth() <= ui.getHeight()) {
                finish(false);
                return;
            }
            SurfaceView surface = (SurfaceView) ui;
            if (!surface.getHolder().getSurface().isValid() || !ui.isShown()) {
                finish(false);
                return;
            }
            Rect frame = surface.getHolder().getSurfaceFrame();
            if (frame.isEmpty()) {
                finish(false);
                return;
            }
            float scale = frame.height() / 737f;
            Rect titleArea = area(frame.width() / 2, 32, -42, 42, 78, scale);
            Rect iconArea = area(0, 617, 50, 98, 665, scale);
            try {
                PixelCopy.request(surface, titleArea, title, result -> {
                    if (closed) return;
                    int titleErrors = result == PixelCopy.SUCCESS ? difference(title, TITLE, false) : -1;
                    if (titleErrors < 0 || titleErrors > 22) {
                        finish(false);
                        return;
                    }
                    try {
                        PixelCopy.request(surface, iconArea, icon, iconResult -> {
                            int iconErrors = iconResult == PixelCopy.SUCCESS ? difference(icon, OTHER_ICON, true) : -1;
                            finish(iconErrors >= 0 && iconErrors <= 23);
                        }, handler);
                    } catch (IllegalArgumentException e) {
                        finish(false);
                    }
                }, handler);
            } catch (IllegalArgumentException e) {
                finish(false);
            }
        }

        private static Rect area(int center, int top, int left, int right, int bottom, float scale) {
            return new Rect(center + Math.round(left * scale), Math.round(top * scale),
                    center + Math.round(right * scale), Math.round(bottom * scale));
        }

        private static int difference(Bitmap bitmap, String[] pattern, boolean blue) {
            int background = Color.red(bitmap.getPixel(0, 0));
            int errors = 0;
            int columns = pattern[0].length();
            for (int y = 0; y < pattern.length; y++) {
                int sampleY = Math.round((y + 0.5f) * bitmap.getHeight() / pattern.length);
                for (int x = 0; x < columns; x++) {
                    int sampleX = Math.round((x + 0.5f) * bitmap.getWidth() / columns);
                    int pixel = bitmap.getPixel(sampleX, sampleY);
                    int red = Color.red(pixel);
                    boolean foreground = blue ? Color.blue(pixel) - red > 75 : Math.abs(red - background) > 85;
                    if (foreground != (pattern[y].charAt(x) == 'x')) errors++;
                }
            }
            return errors;
        }

        private void finish(boolean visible) {
            if (closed) return;
            show(visible);
            handler.postDelayed(poll, 500);
        }

        private void show(boolean visible) {
            if (!visible) {
                if (popup != null) popup.dismiss();
                popup = null;
                return;
            }
            if (popup != null || !owner.hasWindowFocus()) return;
            Button button = new Button(owner);
            button.setText("信号灯蓝牙");
            button.setAllCaps(false);
            button.setTextSize(18);
            button.setTextColor(Color.WHITE);
            button.setPadding(0, 0, 0, 0);
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xFF1966FF);
            background.setCornerRadius(dp(9));
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), background, null));
            button.setOnClickListener(view -> BleRuntime.openSettings(owner));
            popup = new PopupWindow(button, dp(140), dp(48), false);
            try {
                popup.showAtLocation(owner.getWindow().getDecorView(), Gravity.TOP | Gravity.RIGHT, dp(24), dp(16));
            } catch (android.view.WindowManager.BadTokenException e) {
                popup = null;
            }
        }

        private int dp(int value) {
            return Math.round(value * owner.getResources().getDisplayMetrics().density);
        }
    }
}
