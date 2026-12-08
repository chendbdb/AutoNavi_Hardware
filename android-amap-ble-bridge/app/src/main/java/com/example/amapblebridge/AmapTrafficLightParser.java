package com.example.amapblebridge;

import amap.traffic.CruiseLights;

import android.content.Intent;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

public final class AmapTrafficLightParser {
    private AmapTrafficLightParser() {}

    public static ParseResult parse(Intent intent) {
        if (intent == null || !BridgeConfig.AMAP_ACTION.equals(intent.getAction())) {
            return ParseResult.ignored("action不匹配");
        }

        int keyType = readInt(intent, "KEY_TYPE", -1);
        if (keyType != BridgeConfig.AMAP_TRAFFIC_LIGHT_KEY_TYPE) {
            return ParseResult.ignored("KEY_TYPE=" + keyType);
        }

        if (readBoolean(intent, "clearLights", false)
                || readBoolean(intent, "EXTRA_CLEAR_LIGHTS", false)) {
            return ParseResult.light(TrafficLight.off(), "clearLights");
        }

        String json = intent.getStringExtra("lightsData");
        if (!TextUtils.isEmpty(json)) {
            try {
                JSONArray array = new JSONArray(json);
                if (array.length() == 0) {
                    return ParseResult.light(TrafficLight.off(), "lightsData=[]");
                }
                CruiseLights cruise = new CruiseLights();
                TrafficLight first = null;
                TrafficLight straight = null;
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    int countdown = optInt(item, "countdown", "countDown",
                            item.optInt("redLightCountDownSeconds", -1));
                    TrafficLight light = normalizeWrapper(new RawLight(
                            optInt(item, "status", "trafficLightStatus", -1), countdown));
                    int direction = item.optInt("dir");
                    cruise.set(direction, light.color.wireCode, countdown);
                    if (first == null && light.color != TrafficLight.Color.OFF) first = light;
                    if (straight == null && direction == CruiseLights.STRAIGHT_INDEX + 1
                            && light.color != TrafficLight.Color.OFF) straight = light;
                }
                if (first == null) {
                    return ParseResult.light(TrafficLight.off(), "无有效灯数据");
                }
                TrafficLight main = straight == null ? first : straight;
                return ParseResult.light(
                        new TrafficLight(main.color, main.countdown, main.sourceStatus, cruise),
                        "lightsData(" + array.length() + ")");
            } catch (Exception e) {
                return ParseResult.error("lightsData解析失败: " + e.getMessage());
            }
        }

        // 兼容参考补丁中的第一盏灯旧字段。
        int status = readInt(intent, "trafficLightStatus", -1);
        if (status >= 0) {
            RawLight light = new RawLight(
                    status,
                    readInt(intent, "redLightCountDownSeconds", -1));
            return ParseResult.light(normalizeCompatibility(light), "兼容字段");
        }
        if (intent.getExtras() != null
                && intent.getExtras().containsKey("trafficLightStatus")
                && status == -1) {
            return ParseResult.light(
                    new TrafficLight(
                            TrafficLight.Color.YELLOW,
                            readInt(intent, "redLightCountDownSeconds", 0),
                            -1),
                    "兼容字段");
        }
        return ParseResult.error("广播中没有lightsData或兼容字段");
    }

    private static TrafficLight normalizeWrapper(RawLight light) {
        // CameraLightInfoWrapper 的 lightsData 实测编码：0=红、1=绿。
        TrafficLight.Color color;
        switch (light.status) {
            case 0: color = TrafficLight.Color.RED; break;
            case 1: color = TrafficLight.Color.GREEN; break;
            case 2: color = TrafficLight.Color.YELLOW; break;
            default: color = TrafficLight.Color.OFF; break;
        }
        return new TrafficLight(color, light.countdown, light.status);
    }

    private static TrafficLight normalizeCompatibility(RawLight light) {
        // KEY_TYPE=0xEAA9 的兼容字段经当前实车确认：1=红、-1=黄、4=绿。
        // -1 在 parse() 中单独映射为黄灯。
        TrafficLight.Color color;
        switch (light.status) {
            case 1: color = TrafficLight.Color.RED; break;
            case 2: color = TrafficLight.Color.YELLOW; break;
            case 4: color = TrafficLight.Color.GREEN; break;
            default: color = TrafficLight.Color.OFF; break;
        }
        return new TrafficLight(color, light.countdown, light.status);
    }

    static int readInt(Intent intent, String key, int fallback) {
        Object value = intent.getExtras() == null ? null : intent.getExtras().get(key);
        if (value instanceof Number) return ((Number) value).intValue();
        if (value instanceof String) {
            try {
                String text = (String) value;
                return text.startsWith("0x")
                        ? Integer.parseInt(text.substring(2), 16)
                        : Integer.parseInt(text);
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    private static boolean readBoolean(Intent intent, String key, boolean fallback) {
        Object value = intent.getExtras() == null ? null : intent.getExtras().get(key);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof String) return Boolean.parseBoolean((String) value);
        return fallback;
    }

    private static int optInt(JSONObject object, String primary, String secondary, int fallback) {
        if (object.has(primary)) return object.optInt(primary, fallback);
        return object.optInt(secondary, fallback);
    }

    private static final class RawLight {
        final int status;
        final int countdown;
        RawLight(int status, int countdown) {
            this.status = status;
            this.countdown = countdown;
        }
    }

    public static final class ParseResult {
        public final TrafficLight light;
        public final String message;
        public final boolean ignored;
        public final boolean error;

        private ParseResult(TrafficLight light, String message, boolean ignored, boolean error) {
            this.light = light;
            this.message = message;
            this.ignored = ignored;
            this.error = error;
        }

        static ParseResult light(TrafficLight light, String message) {
            return new ParseResult(light, message, false, false);
        }
        static ParseResult ignored(String message) {
            return new ParseResult(null, message, true, false);
        }
        static ParseResult error(String message) {
            return new ParseResult(null, message, false, true);
        }
    }
}
