package com.example.amapblebridge;

import java.util.UUID;

public final class BridgeConfig {
    private BridgeConfig() {}

    public static final String AMAP_ACTION = "AUTONAVI_STANDARD_BROADCAST_SEND";
    public static final int AMAP_TRAFFIC_LIGHT_KEY_TYPE = 0xEAA9;

    public static final String DEVICE_NAME = "AMAP-TRAFFIC-LIGHT";
    public static final UUID SERVICE_UUID =
            UUID.fromString("7d9b0001-9f30-4b51-9d4f-7a1b3e1a0001");
    public static final UUID COMMAND_UUID =
            UUID.fromString("7d9b0002-9f30-4b51-9d4f-7a1b3e1a0001");

    public static final String ACTION_STATE = "com.example.amapblebridge.STATE";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_RAW = "raw";
    public static final String EXTRA_TEST_COLOR = "test_color";

    public static final long SCAN_RETRY_MS = 5_000L;
}
