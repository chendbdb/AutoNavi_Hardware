package amap.trafficlight.flasher;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    public static final String EXTRA_OPENED_FROM_BRIDGE = "amap.trafficlight.flasher.OPENED_FROM_BRIDGE";
    private static final String BUILT_IN_C3_NAME = "内置 C3 v1.4.2 · 音量与亮度";
    private static final String USB_PERMISSION = "amap.trafficlight.flasher.USB_PERMISSION";
    private static final int PICK_FIRMWARE = 1;
    private static final int BACKGROUND = 0xfff1f5f3;
    private static final int INK = 0xff17333b;
    private static final int MUTED = 0xff475e60;
    private static final int ACCENT = 0xff176550;
    private static final int ERROR = 0xffa42a26;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<UsbSerialDriver> devices = new ArrayList<>();
    private UsbManager usbManager;
    private Spinner devicePicker;
    private Button back;
    private Button selectC3;
    private Button selectFile;
    private Button refresh;
    private Button detect;
    private Button start;
    private ProgressBar progress;
    private TextView deviceStatus;
    private TextView firmwareStatus;
    private TextView operationStatus;
    private TextView progressText;
    private TextView bootStatus;
    private Switch bootSwitch;
    private Button bootPermission;
    private String fileName;
    private boolean busy;
    private UsbSerialDriver awaitingPermission;
    private FirmwareImage pendingImage;
    private FirmwareImage image;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (USB_PERMISSION.equals(intent.getAction())) {
                handlePermission(intent);
            } else {
                refreshDevices();
                if (awaitingPermission != null && !isAttached(awaitingPermission.getDevice())) {
                    awaitingPermission = null;
                    pendingImage = null;
                    finishOperation("USB 已断开，请连接设备后重试", true);
                }
            }
        }
    };

    @Override
    @SuppressLint("UnspecifiedRegisterReceiverFlag") // The fallback only runs before API 33.
    public void onCreate(Bundle state) {
        super.onCreate(state);
        usbManager = (UsbManager) getSystemService(USB_SERVICE);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Build.VERSION.SDK_INT >= 26 ? Color.TRANSPARENT : INK);
        int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            flags |= View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        buildScreen();
        IntentFilter filter = new IntentFilter(USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(usbReceiver, filter);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDevices();
        updateBootStatus();
        if (bootSwitch != null) BootReceiver.cancelNotification(this);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(usbReceiver);
        worker.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (!busy) super.onBackPressed();
    }

    private void buildScreen() {
        LinearLayout root = vertical();
        root.setBackgroundColor(BACKGROUND);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout page = vertical();
        page.setPadding(dp(20), dp(22), dp(20), dp(24));
        scroll.addView(page);

        boolean openedFromBridge = getIntent().getBooleanExtra(EXTRA_OPENED_FROM_BRIDGE, false);
        if (openedFromBridge) {
            back = button("返回首页", false);
            back.setOnClickListener(view -> onBackPressed());
            LinearLayout.LayoutParams backLayout = new LinearLayout.LayoutParams(-2, -2);
            backLayout.bottomMargin = dp(12);
            page.addView(back, backLayout);
        }

        LinearLayout header = vertical();
        header.setPadding(dp(20), dp(20), dp(20), dp(20));
        header.setBackground(surface(INK, 0, 18));
        header.addView(label("信号灯固件烧录", 28, Color.WHITE, true));
        add(header, label("ESP32-C3 · USB OTG" + versionLabel(), 14, 0xffade9d2, false), 7);
        page.addView(header);

        if (!openedFromBridge && checkSelfPermission(Manifest.permission.RECEIVE_BOOT_COMPLETED)
                == PackageManager.PERMISSION_GRANTED) {
            addBootSettings(page);
        }
        LinearLayout usbCard = card(page, "USB 设备");
        deviceStatus = label("", 14, MUTED, false);
        add(usbCard, deviceStatus, 6);
        devicePicker = new Spinner(this, Spinner.MODE_DROPDOWN);
        devicePicker.setContentDescription("选择 USB 设备");
        usbCard.addView(devicePicker, new LinearLayout.LayoutParams(-1, dp(46)));
        refresh = button("刷新 USB 设备", false);
        refresh.setOnClickListener(view -> refreshDevices());
        add(usbCard, refresh, 4);
        detect = button("检测芯片", false);
        detect.setOnClickListener(view -> {
            UsbSerialDriver driver = selectedDevice();
            if (!busy && driver != null) requestDevice(driver, null);
        });
        add(usbCard, detect, 8);
        add(usbCard, label("若连接下载模式失败，按住 BOOT，按一下 RESET，再松开 BOOT 后重试。", 14, MUTED, false), 9);

        LinearLayout firmwareCard = card(page, "固件");
        selectC3 = button(BUILT_IN_C3_NAME, false);
        selectC3.setOnClickListener(view -> loadFirmware(FirmwareImage.Chip.C3, null));
        add(firmwareCard, selectC3, 10);
        selectFile = button("导入合并固件 .bin", false);
        selectFile.setOnClickListener(view -> pickFile());
        add(firmwareCard, selectFile, 8);
        firmwareStatus = label("请选择要烧录的固件", 14, MUTED, false);
        add(firmwareCard, firmwareStatus, 10);

        LinearLayout flashCard = card(page, "烧录");
        operationStatus = label("连接设备并选择固件后即可开始", 14, MUTED, false);
        operationStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(flashCard, operationStatus, 6);
        LinearLayout progressRow = new LinearLayout(this);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
        progressRow.addView(progress, new LinearLayout.LayoutParams(0, dp(12), 1));
        progressText = label("0%", 14, INK, true);
        progressText.setGravity(Gravity.END);
        progressRow.addView(progressText, new LinearLayout.LayoutParams(dp(54), dp(24)));
        add(flashCard, progressRow, 12);
        start = button("开始烧录", true);
        start.setOnClickListener(view -> confirmFlash());
        add(flashCard, start, 10);
        setContentView(root);
        updateButtons();
    }

    private void addBootSettings(LinearLayout page) {
        LinearLayout bootCard = card(page, "启动设置");
        bootSwitch = new Switch(this);
        bootSwitch.setText("开机自动启动");
        bootSwitch.setTextColor(INK);
        bootSwitch.setMinHeight(dp(48));
        bootSwitch.setChecked(BootReceiver.isEnabled(this));
        bootCard.addView(bootSwitch, new LinearLayout.LayoutParams(-1, -2));
        bootStatus = label("", 14, MUTED, false);
        add(bootCard, bootStatus, 4);
        bootPermission = button("允许开机打开界面", false);
        bootPermission.setOnClickListener(view -> {
            Intent settings = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            try {
                startActivity(settings);
            } catch (android.content.ActivityNotFoundException e) {
                bootStatus.setText("设备未提供此设置，可通过开机通知打开。");
            }
        });
        add(bootCard, bootPermission, 8);
        bootSwitch.setOnCheckedChangeListener((view, checked) -> {
            BootReceiver.setEnabled(this, checked);
            updateBootStatus();
            if (checked && Build.VERSION.SDK_INT >= 33 && !BootReceiver.canOpenApp(this)
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2);
            }
        });
    }

    private void updateBootStatus() {
        if (bootSwitch == null) return;
        boolean enabled = bootSwitch.isChecked();
        boolean canOpen = BootReceiver.canOpenApp(this);
        bootPermission.setVisibility(enabled && !canOpen ? View.VISIBLE : View.GONE);
        if (!enabled) {
            bootStatus.setText("开启后，设备启动时打开烧录工具。");
        } else if (canOpen) {
            bootStatus.setText("开机后打开烧录界面，写入固件仍需手动确认。");
        } else {
            bootStatus.setText("Android 10 及以上需允许显示在其他应用上层才能自动打开。"
                    + "也可以开启通知，开机后点通知打开。");
        }
    }

    private String versionLabel() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return version == null ? "" : " · v" + version;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private void refreshDevices() {
        UsbSerialDriver previous = selectedDevice();
        devices.clear();
        devices.addAll(UsbSerialProber.getDefaultProber().findAllDrivers(usbManager));
        Collections.sort(devices, (first, second) -> Integer.compare(
                first.getDevice().getDeviceId(), second.getDevice().getDeviceId()));
        List<String> names = new ArrayList<>();
        int selection = 0;
        for (int i = 0; i < devices.size(); i++) {
            UsbSerialDriver driver = devices.get(i);
            UsbDevice device = driver.getDevice();
            names.add(deviceLabel(driver));
            if (previous != null && previous.getDevice().equals(device)) selection = i;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        devicePicker.setAdapter(adapter);
        devicePicker.setVisibility(devices.isEmpty() ? View.GONE : View.VISIBLE);
        if (!devices.isEmpty()) devicePicker.setSelection(selection);
        deviceStatus.setText(devices.isEmpty() ? "未检测到可用的 USB 串口设备" : "选择要烧录的 USB 设备");
        updateButtons();
    }

    private UsbSerialDriver selectedDevice() {
        int index = devicePicker.getSelectedItemPosition();
        return index >= 0 && index < devices.size() ? devices.get(index) : null;
    }

    private String deviceLabel(UsbSerialDriver driver) {
        UsbDevice device = driver.getDevice();
        String name = device.getProductName();
        if (name != null) name = name.replace("\0", "").trim();
        if (name == null || name.isEmpty()) {
            name = driver.getClass().getSimpleName().replace("SerialDriver", "");
        }
        return String.format(Locale.ROOT, "%s · %04X:%04X%s", name, device.getVendorId(), device.getProductId(),
                devices.size() > 1 ? " · #" + device.getDeviceId() : "");
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, PICK_FIRMWARE);
        } catch (android.content.ActivityNotFoundException e) {
            finishOperation("设备没有可用的文件选择器", true);
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FIRMWARE && result == RESULT_OK && data != null && data.getData() != null) {
            loadFirmware(null, data.getData());
        }
    }

    private void loadFirmware(FirmwareImage.Chip bundled, Uri uri) {
        image = null;
        fileName = null;
        firmwareStatus.setText("正在检查固件…");
        setProgress("正在读取固件…", 0, false);
        setBusy(true);
        worker.execute(() -> {
            try {
                String name = bundled == null ? displayName(uri) : BUILT_IN_C3_NAME;
                try (InputStream input = bundled == null ? getContentResolver().openInputStream(uri)
                        : getAssets().open("firmware/" + bundled.asset + ".merged.bin")) {
                    if (input == null) throw new IOException("无法读取固件文件");
                    FirmwareImage loaded = FirmwareImage.fromMerged(input, bundled);
                    onUi(() -> {
                        image = loaded;
                        fileName = name;
                        firmwareStatus.setText(name + "\n" + (bundled == null ? loaded.chip.label + " · " : "")
                                + ((loaded.bytes + 1023) / 1024) + " KB 待写入");
                        finishOperation("固件已通过检查", false);
                    });
                }
            } catch (IOException | RuntimeException e) {
                onUi(() -> {
                    firmwareStatus.setText("请选择要烧录的固件");
                    finishOperation(readableError(e), true);
                });
            }
        });
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return "导入的固件";
    }

    private void confirmFlash() {
        UsbSerialDriver driver = selectedDevice();
        FirmwareImage selected = image;
        if (busy || driver == null || selected == null) return;
        String overwritten = selected.segments.length == 1
                ? "导入镜像将从 0x0 连续覆盖 Flash，镜像范围内的设备数据可能被清除。"
                : "此操作会覆盖引导程序、分区表、OTA 启动记录和信号灯应用。";
        new AlertDialog.Builder(this).setTitle("烧录 " + selected.chip.label)
                .setMessage(fileName + "\n" + deviceLabel(driver) + "\n\n" + overwritten
                        + "\n\n烧录期间请保持 App 打开，并保持 USB 连接。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认烧录", (dialog, which) -> requestDevice(driver, selected))
                .show();
    }

    private void requestDevice(UsbSerialDriver driver, FirmwareImage selected) {
        if (!isAttached(driver.getDevice())) {
            refreshDevices();
            finishOperation("USB 已断开，请连接设备后重试", true);
            return;
        }
        setProgress("正在打开 USB 设备…", 0, false);
        setBusy(true);
        if (usbManager.hasPermission(driver.getDevice())) {
            runDeviceOperation(driver, selected);
            return;
        }
        awaitingPermission = driver;
        pendingImage = selected;
        setProgress("请允许 App 访问 USB 设备", 0, false);
        int flags = PendingIntent.FLAG_ONE_SHOT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pending = PendingIntent.getBroadcast(this, 0,
                new Intent(USB_PERMISSION).setPackage(getPackageName()), flags);
        try {
            usbManager.requestPermission(driver.getDevice(), pending);
        } catch (RuntimeException e) {
            awaitingPermission = null;
            pendingImage = null;
            pending.cancel();
            finishOperation(readableError(e), true);
        }
    }

    @SuppressWarnings("deprecation")
    private void handlePermission(Intent intent) {
        UsbSerialDriver driver = awaitingPermission;
        if (driver == null) return;
        UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        if (device == null || !device.equals(driver.getDevice())) return;
        awaitingPermission = null;
        FirmwareImage selected = pendingImage;
        pendingImage = null;
        if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                && usbManager.hasPermission(device)) {
            runDeviceOperation(driver, selected);
        } else {
            finishOperation("USB 授权被拒绝，请重新开始并允许设备访问", true);
        }
    }

    private boolean isAttached(UsbDevice device) {
        return usbManager.getDeviceList().containsKey(device.getDeviceName());
    }

    private void runDeviceOperation(UsbSerialDriver driver, FirmwareImage selected) {
        worker.execute(() -> {
            try {
                String details = useDevice(driver, selected);
                onUi(() -> {
                    if (details != null) finishOperation(details, false);
                    else setBusy(false);
                });
            } catch (IOException | RuntimeException e) {
                onUi(() -> finishOperation(readableError(e), true));
            }
        });
    }

    private String useDevice(UsbSerialDriver driver, FirmwareImage selected) throws IOException {
        UsbDeviceConnection connection = usbManager.openDevice(driver.getDevice());
        if (connection == null) throw new IOException("无法打开 USB 设备，请重新连接并授权");
        UsbSerialPort port = driver.getPorts().get(0);
        try {
            port.open(connection);
            port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            UsbDevice device = driver.getDevice();
            if (device.getVendorId() == 0x303a && device.getProductId() == 0x1001) {
                onUi(() -> setProgress("正在切换 USB 下载模式…", 0, false));
                enterNativeDownloadMode(port);
            }
            EspRom rom = new EspRom(new EspRom.Serial() {
                @Override
                public void write(byte[] bytes, int timeout) throws IOException {
                    port.write(bytes, timeout);
                }

                @Override
                public int read(byte[] bytes, int timeout) throws IOException {
                    return port.read(bytes, timeout);
                }
            });
            if (selected == null) {
                onUi(() -> setProgress("正在检测 ESP32 下载模式…", 0, false));
                return rom.inspect();
            }
            rom.flash(selected, (status, percent) -> onUi(() -> setProgress(status, percent, false)));
            return null;
        } finally {
            if (port.isOpen()) {
                try {
                    port.close();
                } catch (IOException ignored) {
                    // A cable disconnect can make serial cleanup fail.
                }
            } else {
                connection.close();
            }
        }
    }

    private static void enterNativeDownloadMode(UsbSerialPort port) throws IOException {
        // Espressif's native USB Serial/JTAG download reset uses both modem-control lines.
        port.setRTS(false);
        port.setDTR(false);
        SystemClock.sleep(100);
        port.setDTR(true);
        SystemClock.sleep(100);
        port.setRTS(true);
        port.setDTR(false);
        SystemClock.sleep(100);
        port.setRTS(false);
        SystemClock.sleep(150);
    }

    private void onUi(Runnable action) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) action.run();
        });
    }

    private void setBusy(boolean value) {
        busy = value;
        if (value) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        updateButtons();
    }

    private void updateButtons() {
        if (back != null) back.setEnabled(!busy);
        devicePicker.setEnabled(!busy);
        refresh.setEnabled(!busy);
        detect.setEnabled(!busy && !devices.isEmpty());
        selectC3.setEnabled(!busy);
        selectFile.setEnabled(!busy);
        start.setEnabled(!busy && image != null && !devices.isEmpty());
        start.setAlpha(start.isEnabled() ? 1f : 0.45f);
    }

    private void finishOperation(String status, boolean error) {
        setProgress(status, progress.getProgress(), error);
        setBusy(false);
    }

    private void setProgress(String status, int percent, boolean error) {
        operationStatus.setText(status);
        operationStatus.setTextColor(error ? ERROR : percent == 100 ? ACCENT : MUTED);
        progress.setProgress(percent);
        progressText.setText(percent + "%");
    }

    private static String readableError(Exception error) {
        String message = error.getLocalizedMessage();
        return message == null || message.trim().isEmpty() ? "操作失败，请重新连接设备后重试" : message;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card(LinearLayout parent, String name) {
        LinearLayout card = vertical();
        card.setPadding(dp(16), dp(15), dp(16), dp(16));
        card.setBackground(surface(Color.WHITE, 0xffd8e4df, 15));
        card.addView(label(name, 18, INK, true));
        add(parent, card, 12);
        return card;
    }

    private void add(LinearLayout layout, View view, int spacing) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(spacing);
        layout.addView(view, params);
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String name, boolean primary) {
        Button button = new Button(this);
        button.setText(name);
        button.setTextSize(14);
        button.setTextColor(primary ? Color.WHITE : INK);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x26457869),
                surface(primary ? ACCENT : 0xffeaf4ef, 0, 9), null));
        return button;
    }

    private GradientDrawable surface(int color, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
