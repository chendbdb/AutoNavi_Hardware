package amap.traffic;

/** A full snapshot in left, straight, right order. */
public final class CruiseLights {
    public static final String CHARACTERISTIC_UUID = "7d9b0003-9f30-4b51-9d4f-7a1b3e1a0001";
    public static final int STRAIGHT_INDEX = 1;

    private final char[] colors = {'O', 'O', 'O'};
    private final int[] seconds = new int[3];

    public char colorAt(int index) {
        return colors[index];
    }

    public int secondsAt(int index) {
        return seconds[index];
    }

    public void set(int direction, char color, int countdown) {
        if (direction < 1 || direction > colors.length || color == 'O') return;
        int index = direction - 1;
        if (colors[index] != 'O') return;
        colors[index] = color;
        seconds[index] = countdown;
    }

    public byte[] toWire(long sequence, char fallbackColor, int fallbackSeconds) {
        byte[] frame = new byte[16];
        for (int i = 0; i < 4; i++) frame[i] = (byte) (sequence >>> (8 * i));
        // Preserve the original lamp's steady state for countdowns above the display range.
        char straight = colorAt(STRAIGHT_INDEX);
        putLight(frame, 4, straight == 'O' ? fallbackColor : straight,
                straight == 'O' ? Math.min(9999, fallbackSeconds) : secondsAt(STRAIGHT_INDEX));
        for (int i = 0; i < colors.length; i++) {
            putLight(frame, 7 + i * 3, colors[i], seconds[i]);
        }
        return frame;
    }

    private static void putLight(byte[] frame, int offset, char color, int countdown) {
        int seconds = color == 'O' || countdown < 0 || countdown > 9999 ? 0 : countdown;
        frame[offset] = (byte) color;
        frame[offset + 1] = (byte) seconds;
        frame[offset + 2] = (byte) (seconds >>> 8);
    }
}
