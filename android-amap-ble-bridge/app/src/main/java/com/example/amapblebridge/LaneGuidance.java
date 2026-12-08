package com.example.amapblebridge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

final class LaneGuidance {
    static final LaneGuidance EMPTY = new LaneGuidance(0, Collections.emptyMap());
    final int count;
    final Map<Integer, Integer> iconsByLaneNumber;

    private LaneGuidance(int count, Map<Integer, Integer> iconsByLaneNumber) {
        this.count = count;
        this.iconsByLaneNumber = Collections.unmodifiableMap(iconsByLaneNumber);
    }

    static LaneGuidance parse(String payload) throws JSONException {
        JSONObject data = new JSONObject(payload);
        if (!data.optBoolean("drive_way_enabled", true)) return EMPTY;
        JSONArray lanes = data.optJSONArray("drive_way_info");
        Map<Integer, Integer> icons = new TreeMap<>();
        if (lanes != null) {
            for (int index = 0; index < lanes.length(); index++) {
                JSONObject lane = lanes.optJSONObject(index);
                if (lane == null) continue;
                int number = lane.optInt("drive_way_number", index);
                int icon = lane.optInt("drive_way_lane_Back_icon",
                        lane.optInt("trafficLaneIcon", lane.optInt("trafficLaneType", -1)));
                if (number >= 0) icons.putIfAbsent(number, icon);
            }
        }
        int declaredCount = data.optInt("drive_way_size", 0);
        int count = declaredCount > 0 ? declaredCount : icons.size();
        return count > 0 ? new LaneGuidance(count, icons) : EMPTY;
    }
}
