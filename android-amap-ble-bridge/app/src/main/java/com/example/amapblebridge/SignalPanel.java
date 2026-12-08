package com.example.amapblebridge;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;

import amap.traffic.LaneDirections;
import amap.traffic.CruiseLights;

/** Renders the current signal or the three directions supplied by a cruise broadcast. */
final class SignalPanel extends LinearLayout {
    enum Size { OVERLAY, PREVIEW, FULLSCREEN }

    private static final int INK = 0xFFF7F9FF;
    private static final int SECONDARY = 0xFFB9C5D9;
    private static final String[] DIRECTIONS = {"↰ 左转", "↑ 直行", "↱ 右转"};
    private static final TrafficLight NO_SIGNAL = TrafficLight.off();
    private final TextView heading;
    private final LinearLayout row;
    private final TextView[] names = new TextView[3];
    private final TextView[] values = new TextView[3];
    private final TextView[] states = new TextView[3];
    private final TextView singleSignal;
    private final TextView laneHeading;
    private final LinearLayout laneRows;
    private final TextView road;
    private final boolean compact;
    private final boolean fullScreen;
    private TrafficLight renderedLight;
    private int renderedAge;
    private boolean renderedCruise;
    private LaneGuidance renderedLanes;

    SignalPanel(Context context, Size size) {
        super(context);
        compact = size == Size.OVERLAY;
        fullScreen = size == Size.FULLSCREEN;
        setOrientation(VERTICAL);
        int padding = dp(context, compact ? 12 : 16);
        setPadding(padding, padding, padding, padding);
        setBackground(surface(context, compact ? 0xF21A273D : 0xFF17243A, 24));

        heading = text(context, compact ? 12 : 15, SECONDARY);
        heading.setGravity(Gravity.START);
        addView(heading);
        row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setBaselineAligned(false);
        LayoutParams rowParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = dp(context, compact ? 5 : 12);
        addView(row, rowParams);
        for (int i = 0; i < names.length; i++) {
            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(context, 3), dp(context, 7), dp(context, 3), dp(context, 8));
            tile.setBackground(surface(context, 0xFF25344D, compact ? 10 : 15));
            LayoutParams params = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            if (i != 0) params.setMarginStart(dp(context, compact ? 4 : 8));
            row.addView(tile, params);

            names[i] = text(context, compact ? 11 : 14, SECONDARY);
            values[i] = text(context, compact ? 19 : fullScreen ? 76 : 42, INK);
            values[i].setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            values[i].setFontFeatureSettings("tnum");
            values[i].setAutoSizeTextTypeUniformWithConfiguration(
                    compact ? 11 : 20, compact ? 22 : fullScreen ? 88 : 48,
                    1, android.util.TypedValue.COMPLEX_UNIT_SP);
            values[i].setMaxLines(1);
            tile.addView(names[i]);
            tile.addView(values[i], new LayoutParams(LayoutParams.MATCH_PARENT,
                    dp(context, compact ? 31 : fullScreen ? 108 : 63)));
            states[i] = text(context, compact ? 11 : 15, INK);
            tile.addView(states[i]);
        }
        singleSignal = addDetail(context, compact ? 11 : 14, SECONDARY, 8);
        laneHeading = addDetail(context, compact ? 12 : 16, INK, 12);
        laneHeading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        laneRows = new LinearLayout(context);
        laneRows.setOrientation(VERTICAL);
        addView(laneRows, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        road = addDetail(context, compact ? 12 : 16, SECONDARY, 12);
        if (compact) {
            road.setMaxLines(2);
            road.setEllipsize(TextUtils.TruncateAt.END);
        }
        render();
    }

    void render() {
        long now = SystemClock.elapsedRealtime();
        long age = now - LiveSignals.receivedAt;
        TrafficLight light = age < LiveSignals.TIMEOUT_MS ? LiveSignals.light : NO_SIGNAL;
        int elapsed = light == NO_SIGNAL ? 0 : (int) (age / 1000);
        boolean cruise = light.cruise != null || LiveSignals.inCruiseAt(now);
        if (light != renderedLight || elapsed != renderedAge || cruise != renderedCruise) {
            renderLights(light, elapsed, cruise);
        }
        LaneGuidance lanes = LiveSignals.lanesAt(now);
        if (lanes != renderedLanes) renderLanes(lanes);
        String roadName = LiveSignals.roadNameAt(now);
        String roadText = roadName.isEmpty() ? "当前道路 · 暂无名称" : "当前道路 · " + roadName;
        if (!TextUtils.equals(roadText, road.getText())) road.setText(roadText);
    }

    private void renderLights(TrafficLight light, int elapsed, boolean cruise) {
        renderedLight = light;
        renderedAge = elapsed;
        renderedCruise = cruise;
        boolean showDirections = cruise && fullScreen;
        boolean hasStraight = light.cruise != null
                && light.cruise.colorAt(CruiseLights.STRAIGHT_INDEX) != 'O';
        if (showDirections) heading.setText("巡航 · 方向信号");
        else if (hasStraight) heading.setText("巡航 · 直行信号");
        else if (cruise) heading.setText("巡航 · 当前信号");
        else heading.setText(light.color == TrafficLight.Color.OFF ? "等待信号灯数据" : "当前信号灯");
        boolean hasUndirectedSignal = showDirections && light.cruise == null && light.color != TrafficLight.Color.OFF;
        singleSignal.setVisibility(hasUndirectedSignal ? View.VISIBLE : View.GONE);
        if (hasUndirectedSignal) {
            String time = light.countdown > 0 ? " " + Math.max(0, light.countdown - elapsed) + " 秒" : "";
            singleSignal.setText("当前信号 · " + colorName(light.color.wireCode) + time + " · 方向未知");
        }
        for (int i = 0; i < names.length; i++) {
            row.getChildAt(i).setVisibility(i == 0 || showDirections ? View.VISIBLE : View.GONE);
            if (i != 0 && !showDirections) continue;
            char color = !showDirections ? light.color.wireCode
                    : light.cruise == null ? 'O' : light.cruise.colorAt(i);
            int seconds = !showDirections ? light.countdown
                    : light.cruise == null ? 0 : light.cruise.secondsAt(i);
            names[i].setText(showDirections ? DIRECTIONS[i] : "");
            names[i].setVisibility(showDirections ? View.VISIBLE : View.GONE);
            int remaining = Math.max(0, seconds - elapsed);
            values[i].setText(color == 'O' || seconds <= 0
                    ? "—" : String.format(Locale.ROOT, "%02d", remaining));
            states[i].setText(colorName(color));
            int tint = color == 'R' ? 0xFFFF939C : color == 'G' ? 0xFF76ECB0
                    : color == 'Y' ? 0xFFFFD77B : SECONDARY;
            states[i].setTextColor(tint);
            values[i].setTextColor(tint);
        }
    }

    private void renderLanes(LaneGuidance lanes) {
        renderedLanes = lanes;
        laneRows.removeAllViews();
        laneHeading.setText(lanes.count > 0 ? "车道 · " + lanes.count + " 条" : "车道 · 暂无数据");
        int shown = 0;
        for (Map.Entry<Integer, Integer> lane : lanes.iconsByLaneNumber.entrySet()) {
            if (compact && shown == 4) break;
            String direction = LaneDirections.label(lane.getValue());
            if ("未知".equals(direction)) direction = "方向未知";
            addLaneRow("第 " + (lane.getKey().longValue() + 1) + " 道 · " + direction);
            shown++;
        }
        if (shown < lanes.iconsByLaneNumber.size()) {
            addLaneRow("另有 " + (lanes.iconsByLaneNumber.size() - shown) + " 条 · 点按全屏查看");
        }
        if (lanes.count > lanes.iconsByLaneNumber.size()) {
            addLaneRow(lanes.iconsByLaneNumber.isEmpty() ? "暂无各车道方向" : "部分车道方向未提供");
        }
    }

    private void addLaneRow(String label) {
        TextView line = text(getContext(), compact ? 11 : 15, SECONDARY);
        line.setGravity(Gravity.START);
        line.setPadding(0, dp(getContext(), compact ? 1 : 3), 0, 0);
        line.setText(label);
        laneRows.addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private TextView addDetail(Context context, int size, int color, int topMargin) {
        TextView detail = text(context, size, color);
        detail.setGravity(Gravity.START);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, topMargin);
        addView(detail, params);
        return detail;
    }

    static String colorName(char color) {
        switch (color) {
            case 'R': return "红灯";
            case 'G': return "绿灯";
            case 'Y': return "黄灯";
            default: return "无数据";
        }
    }

    private static TextView text(Context context, int size, int color) {
        TextView text = new TextView(context);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setGravity(Gravity.CENTER);
        return text;
    }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable surface(Context context, int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radius));
        return drawable;
    }
}
