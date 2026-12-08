package com.example.amapblebridge;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import amap.traffic.CruiseLights;

@SuppressLint({"MissingPermission", "UnspecifiedRegisterReceiverFlag"})
public final class BridgeService extends Service {
    public static final String ACTION_START = "com.example.amapblebridge.START";
    public static final String ACTION_STOP = "com.example.amapblebridge.STOP";
    public static final String ACTION_TEST = "com.example.amapblebridge.TEST";

    private static final String TAG = "AmapBleBridge";
    private static final String CHANNEL_ID = "bridge";
    private static final int NOTIFICATION_ID = 1001;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong sequence = new AtomicLong();
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic commandCharacteristic;
    private BluetoothGattCharacteristic cruiseCharacteristic;
    private BluetoothGattCharacteristic buzzerCharacteristic;
    private SharedPreferences settings;
    private boolean buzzerPending;
    private int buzzerAttempts;
    private TrafficLight pendingCommand;
    private boolean writeInFlight;
    private boolean scanning;
    static String currentStatus;
    static String buzzerStatus;
    private final SharedPreferences.OnSharedPreferenceChangeListener settingsListener = (prefs, key) -> {
        if (BridgeConfig.BUZZER_ENABLED.equals(key) && buzzerCharacteristic != null) {
            queueBuzzerSetting();
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            stopScan();
            publish("发现 " + safeDeviceName(device) + "，正在连接…", "");
            connect(device);
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            publish("BLE 扫描失败，错误码 " + errorCode + "，稍后重试", "");
            scheduleScan();
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt bluetoothGatt,
                                            int status, int newState) {
            if (bluetoothGatt != gatt) return;
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                publish("BLE 已连接，正在发现服务…", "");
                if (!hasConnectPermission()) return;
                bluetoothGatt.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                publish("BLE 已断开，正在重连…", "");
                commandCharacteristic = null;
                cruiseCharacteristic = null;
                buzzerCharacteristic = null;
                buzzerPending = false;
                buzzerStatus = null;
                writeInFlight = false;
                pendingCommand = null;
                closeGatt(bluetoothGatt);
                scheduleScan();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt bluetoothGatt, int status) {
            if (bluetoothGatt != gatt) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                publish("服务发现失败：" + status, "");
                reconnectLater();
                return;
            }
            BluetoothGattService service =
                    bluetoothGatt.getService(BridgeConfig.SERVICE_UUID);
            commandCharacteristic = service == null
                    ? null : service.getCharacteristic(BridgeConfig.COMMAND_UUID);
            cruiseCharacteristic = service == null ? null
                    : service.getCharacteristic(UUID.fromString(CruiseLights.CHARACTERISTIC_UUID));
            buzzerCharacteristic = service == null ? null
                    : service.getCharacteristic(BridgeConfig.BUZZER_UUID);
            if (commandCharacteristic == null) {
                publish("设备缺少约定的 BLE 服务，请确认烧录的是本项目固件", "");
                reconnectLater();
                return;
            }
            buzzerStatus = buzzerCharacteristic == null ? "设备固件暂不支持 App 控制蜂鸣器" : "正在同步到设备";
            publish("已连接 " + BridgeConfig.DEVICE_NAME, "");
            if (buzzerCharacteristic != null) queueBuzzerSetting();
            else flushPending();
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt bluetoothGatt,
                                          BluetoothGattCharacteristic characteristic,
                                          int status) {
            if (bluetoothGatt != gatt) return;
            writeInFlight = false;
            if (characteristic == buzzerCharacteristic) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    retryBuzzerSetting();
                } else if (!buzzerPending) {
                    buzzerStatus = settings.getBoolean(BridgeConfig.BUZZER_ENABLED, true)
                            ? "设备提示音已开启" : "设备已静音";
                }
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                publish("BLE 写入失败：" + status, "");
                if (characteristic == buzzerCharacteristic && buzzerPending) return;
            }
            flushPending();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, notification("正在启动桥接…"));
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();

        settings = getSharedPreferences(BridgeConfig.SETTINGS, MODE_PRIVATE);
        settings.registerOnSharedPreferenceChangeListener(settingsListener);
        LiveSignals.acquire(this);
        LiveSignals.forwarder = (parsed, raw) -> {
            if (parsed.error) {
                publish("广播解析错误：" + parsed.message, raw);
                return;
            }
            sendLight(parsed.light);
        };
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_TEST.equals(action)) {
            String code = intent.getStringExtra(BridgeConfig.EXTRA_TEST_COLOR);
            TrafficLight.Color color = colorFromCode(code);
            TrafficLight light = new TrafficLight(
                    color, color == TrafficLight.Color.OFF ? 0 : 5, -1);
            LiveSignals.show(light);
            sendLight(light);
            publish("手动测试：" + light, "");
        }
        ensureScanningOrConnected();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        stopScan();
        LiveSignals.forwarder = null;
        LiveSignals.release(this);
        settings.unregisterOnSharedPreferenceChangeListener(settingsListener);
        currentStatus = null;
        buzzerStatus = null;
        if (gatt != null && hasConnectPermission()) {
            gatt.disconnect();
            gatt.close();
        }
        gatt = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureScanningOrConnected() {
        if (!hasBlePermissions()) {
            publish("缺少附近设备权限，请返回 App 授权后重试", "");
            return;
        }
        if (adapter == null) {
            publish("本机不支持蓝牙", "");
            return;
        }
        if (!adapter.isEnabled()) {
            publish("蓝牙未开启", "");
            return;
        }
        if (gatt == null && !scanning) startScan();
    }

    private void startScan() {
        if (!hasScanPermission() || adapter == null) return;
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            publish("无法创建 BLE 扫描器", "");
            return;
        }
        ScanFilter filter = new ScanFilter.Builder()
                .setServiceUuid(new ParcelUuid(BridgeConfig.SERVICE_UUID))
                .build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        scanning = true;
        publish("正在扫描 " + BridgeConfig.DEVICE_NAME + "…", "");
        scanner.startScan(Collections.singletonList(filter), settings, scanCallback);
    }

    private void stopScan() {
        if (!scanning) return;
        scanning = false;
        if (scanner != null && hasScanPermission()) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception e) {
                Log.w(TAG, "stopScan", e);
            }
        }
    }

    private void scheduleScan() {
        mainHandler.removeCallbacks(scanRetry);
        mainHandler.postDelayed(scanRetry, BridgeConfig.SCAN_RETRY_MS);
    }

    private final Runnable scanRetry = this::ensureScanningOrConnected;

    private void connect(BluetoothDevice device) {
        if (!hasConnectPermission()) return;
        if (gatt != null) {
            gatt.close();
        }
        gatt = device.connectGatt(this, false, gattCallback,
                BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, mainHandler);
    }

    private void reconnectLater() {
        BluetoothGatt old = gatt;
        commandCharacteristic = null;
        cruiseCharacteristic = null;
        buzzerCharacteristic = null;
        buzzerPending = false;
        buzzerStatus = null;
        writeInFlight = false;
        gatt = null;
        if (old != null) closeGatt(old);
        scheduleScan();
    }

    private void closeGatt(BluetoothGatt target) {
        if (hasConnectPermission()) {
            try {
                target.close();
            } catch (Exception e) {
                Log.w(TAG, "closeGatt", e);
            }
        }
        if (gatt == target) gatt = null;
    }

    private void sendLight(TrafficLight light) {
        pendingCommand = light;
        flushPending();
    }

    private void queueBuzzerSetting() {
        buzzerAttempts = 0;
        buzzerPending = true;
        buzzerStatus = "正在同步到设备";
        flushPending();
    }

    private void retryBuzzerSetting() {
        buzzerPending = buzzerAttempts < 3;
        if (buzzerPending) mainHandler.postDelayed(this::flushPending, 250);
        else buzzerStatus = "蜂鸣器设置同步失败，可重新切换开关";
    }

    @SuppressWarnings("deprecation")
    private synchronized void flushPending() {
        if (writeInFlight || gatt == null || commandCharacteristic == null
                || !hasConnectPermission()) return;

        if (buzzerPending) {
            buzzerPending = false;
            buzzerAttempts++;
            byte enabled = (byte) (settings.getBoolean(BridgeConfig.BUZZER_ENABLED, true) ? 1 : 0);
            if (!startWrite(buzzerCharacteristic, new byte[]{enabled})) retryBuzzerSetting();
            if (writeInFlight || buzzerPending) return;
        }
        if (pendingCommand == null) return;
        TrafficLight light = pendingCommand;
        pendingCommand = null;
        BluetoothGattCharacteristic destination = light.cruise != null && cruiseCharacteristic != null
                ? cruiseCharacteristic : commandCharacteristic;
        long nextSequence = sequence.incrementAndGet();
        byte[] value = destination == cruiseCharacteristic
                ? light.cruise.toWire(nextSequence, light.color.wireCode, light.countdown)
                : light.toWire(nextSequence).getBytes(StandardCharsets.US_ASCII);
        if (!startWrite(destination, value)) {
            pendingCommand = light;
            publish("BLE 写入未启动，将在下一状态时重试", "");
        }
    }

    @SuppressWarnings("deprecation")
    private boolean startWrite(BluetoothGattCharacteristic destination, byte[] value) {
        if (Build.VERSION.SDK_INT >= 33) {
            int result = gatt.writeCharacteristic(destination, value,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            writeInFlight = result == BluetoothGatt.GATT_SUCCESS;
        } else {
            destination.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            destination.setValue(value);
            writeInFlight = gatt.writeCharacteristic(destination);
        }
        return writeInFlight;
    }

    private boolean hasBlePermissions() {
        return hasScanPermission() && hasConnectPermission();
    }

    private boolean hasScanPermission() {
        return Build.VERSION.SDK_INT < 31
                ? checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                : checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasConnectPermission() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
    }

    private String safeDeviceName(BluetoothDevice device) {
        if (!hasConnectPermission()) return device.getAddress();
        String name = device.getName();
        return name == null ? device.getAddress() : name;
    }

    private TrafficLight.Color colorFromCode(String code) {
        if ("R".equalsIgnoreCase(code)) return TrafficLight.Color.RED;
        if ("Y".equalsIgnoreCase(code)) return TrafficLight.Color.YELLOW;
        if ("G".equalsIgnoreCase(code)) return TrafficLight.Color.GREEN;
        return TrafficLight.Color.OFF;
    }

    private void publish(String state, String raw) {
        currentStatus = state;
        Log.i(TAG, state + (raw.isEmpty() ? "" : " " + raw));
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification(state));
        Intent update = new Intent(BridgeConfig.ACTION_STATE)
                .setPackage(getPackageName())
                .putExtra(BridgeConfig.EXTRA_STATE, state)
                .putExtra(BridgeConfig.EXTRA_RAW, raw);
        sendBroadcast(update);
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "高德信号灯桥接", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("保持高德广播接收和 BLE 连接");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private Notification notification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        android.app.PendingIntent pending = android.app.PendingIntent.getActivity(
                this, 0, open,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        | android.app.PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("高德信号灯 BLE 桥接")
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }
}
