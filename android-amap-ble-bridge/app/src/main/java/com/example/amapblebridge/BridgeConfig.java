package com.example.amapblebridge;

import java.util.UUID;
import android.content.SharedPreferences;

public final class BridgeConfig {
    private BridgeConfig() {}

    public static final String AMAP_ACTION = "AUTONAVI_STANDARD_BROADCAST_SEND";
    public static final int AMAP_TRAFFIC_LIGHT_KEY_TYPE = 0xEAA9;
    static final int AMAP_LANE_KEY_TYPE = 13012;
    static final int AMAP_GUIDANCE_KEY_TYPE = 10001;
    static final int AMAP_CURRENT_ROAD_KEY_TYPE = 60021;

    public static final String DEVICE_NAME = "AMAP-TRAFFIC-LIGHT";
    public static final UUID SERVICE_UUID =
            UUID.fromString("7d9b0001-9f30-4b51-9d4f-7a1b3e1a0001");
    public static final UUID COMMAND_UUID =
            UUID.fromString("7d9b0002-9f30-4b51-9d4f-7a1b3e1a0001");
    public static final UUID BUZZER_UUID =
            UUID.fromString("7d9b0004-9f30-4b51-9d4f-7a1b3e1a0001");
    public static final String SETTINGS = "bridge_settings";
    public static final String BUZZER_ENABLED = "buzzer_enabled";
    static final UUID OPTIONS_UUID = UUID.fromString("7d9b0005-9f30-4b51-9d4f-7a1b3e1a0001");
    static final String TEN_SECOND_BEEP = "ten_second_beep";
    static final String MIRROR_DISPLAY = "mirror_display";
    static final String COMMON_ANODE = "common_anode";
    static final String AUTO_START = "auto_start";

    static byte deviceOptions(SharedPreferences settings, boolean supportsOptions) {
        int flags = settings.getBoolean(BUZZER_ENABLED, true) ? 1 : 0;
        if (supportsOptions) {
            if (settings.getBoolean(TEN_SECOND_BEEP, false)) flags |= 1 << 1;
            if (settings.getBoolean(MIRROR_DISPLAY, false)) flags |= 1 << 2;
            if (settings.getBoolean(COMMON_ANODE, false)) flags |= 1 << 3;
        }
        return (byte) flags;
    }

    public static final String ACTION_STATE = "com.example.amapblebridge.STATE";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_RAW = "raw";
    public static final String EXTRA_TEST_COLOR = "test_color";

    public static final long SCAN_RETRY_MS = 5_000L;
}
