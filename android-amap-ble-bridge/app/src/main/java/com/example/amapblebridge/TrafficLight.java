package com.example.amapblebridge;

import java.util.Locale;

public final class TrafficLight {
    public enum Color {
        RED('R'), YELLOW('Y'), GREEN('G'), OFF('O');
        public final char wireCode;
        Color(char wireCode) { this.wireCode = wireCode; }
    }

    public final Color color;
    public final int countdown;
    public final int sourceStatus;

    public TrafficLight(Color color, int countdown, int sourceStatus) {
        this.color = color;
        this.countdown = Math.max(0, countdown);
        this.sourceStatus = sourceStatus;
    }

    public static TrafficLight off() {
        return new TrafficLight(Color.OFF, 0, -1);
    }

    public String toWire(long sequence) {
        return String.format(Locale.US, "TL1,%d,%c,%d\n",
                sequence, color.wireCode, countdown);
    }

    @Override
    public String toString() {
        return color + "  " + countdown + "秒  status=" + sourceStatus;
    }
}
