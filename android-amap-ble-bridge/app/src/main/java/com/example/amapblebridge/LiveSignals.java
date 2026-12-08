package com.example.amapblebridge;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import org.json.JSONException;

import java.util.function.BiConsumer;

/** Shares the latest navigation broadcast across the three display surfaces on the main thread. */
final class LiveSignals {
    private LiveSignals() {}

    static final long TIMEOUT_MS = 8_000;
    private static final long LANE_TIMEOUT_MS = 20_000;
    private static final long ROAD_TIMEOUT_MS = 30_000;
    static TrafficLight light = TrafficLight.off();
    static long receivedAt;
    static String raw = "";
    static BiConsumer<AmapTrafficLightParser.ParseResult, String> forwarder;
    private static LaneGuidance lanes = LaneGuidance.EMPTY;
    private static long lanesAt;
    private static String roadName = "";
    private static long roadNameAt;
    private static boolean cruiseGuidance;
    private static long guidanceAt;
    private static int owners;
    private static final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!BridgeConfig.AMAP_ACTION.equals(intent.getAction())) return;
            int keyType = AmapTrafficLightParser.readInt(intent, "KEY_TYPE", -1);
            long now = SystemClock.elapsedRealtime();
            switch (keyType) {
                case BridgeConfig.AMAP_LANE_KEY_TYPE:
                    raw = String.valueOf(intent.getExtras());
                    updateLanes(intent, now);
                    return;
                case BridgeConfig.AMAP_GUIDANCE_KEY_TYPE:
                    raw = String.valueOf(intent.getExtras());
                    int type = AmapTrafficLightParser.readInt(intent, "TYPE", -1);
                    if (type >= 0) {
                        cruiseGuidance = type == 2;
                        guidanceAt = now;
                    }
                    updateRoadName(intent, "CUR_ROAD_NAME", now);
                    return;
                case BridgeConfig.AMAP_CURRENT_ROAD_KEY_TYPE:
                    raw = String.valueOf(intent.getExtras());
                    updateRoadName(intent, "curRoadName", now);
                    return;
                default:
                    break;
            }
            AmapTrafficLightParser.ParseResult result = AmapTrafficLightParser.parse(intent);
            if (result.ignored) return;
            raw = String.valueOf(intent.getExtras());
            if (!result.error) show(result.light);
            if (forwarder != null) forwarder.accept(result, raw);
        }
    };

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    static void acquire(Context context) {
        if (owners++ != 0) return;
        Context app = context.getApplicationContext();
        IntentFilter filter = new IntentFilter(BridgeConfig.AMAP_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            app.registerReceiver(receiver, filter);
        }
    }

    static void release(Context context) {
        if (--owners == 0) context.getApplicationContext().unregisterReceiver(receiver);
    }

    static void show(TrafficLight newLight) {
        light = newLight;
        receivedAt = SystemClock.elapsedRealtime();
    }

    static LaneGuidance lanesAt(long now) {
        return now - lanesAt < LANE_TIMEOUT_MS ? lanes : LaneGuidance.EMPTY;
    }

    static String roadNameAt(long now) {
        return now - roadNameAt < ROAD_TIMEOUT_MS ? roadName : "";
    }

    static boolean inCruiseAt(long now) {
        return cruiseGuidance && now - guidanceAt < ROAD_TIMEOUT_MS;
    }

    private static void updateLanes(Intent intent, long now) {
        lanes = LaneGuidance.EMPTY;
        lanesAt = now;
        for (String key : new String[]{"EXTRA_DRIVE_WAY", "drive_way_info_json", "driveWayInfo"}) {
            String payload = readString(intent, key);
            if (payload == null || payload.isEmpty()) continue;
            try {
                lanes = LaneGuidance.parse(payload);
            } catch (JSONException e) {
                raw = "车道报文解析失败：" + e.getMessage() + "\n" + raw;
            }
            return;
        }
    }

    private static void updateRoadName(Intent intent, String key, long now) {
        String value = readString(intent, key);
        if (value == null) return;
        if (!roadNameAt(now).isEmpty() && !value.isEmpty() && !roadName.equals(value)) {
            lanes = LaneGuidance.EMPTY;
        }
        roadName = value;
        roadNameAt = now;
    }

    private static String readString(Intent intent, String key) {
        Bundle extras = intent.getExtras();
        Object value = extras == null ? null : extras.get(key);
        return value instanceof String ? ((String) value).trim() : null;
    }
}
