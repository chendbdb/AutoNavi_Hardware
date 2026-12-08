package amap.traffic;

/** AMap drive_way_lane_Back_icon labels shared by the bridge and the integrated logger. */
public final class LaneDirections {
    private LaneDirections() {}

    public static String label(int icon) {
        switch (icon) {
            case 0: case 15: return "直行";
            case 1: case 16: return "左转";
            case 2: case 17: case 30: case 31: return "左转+直行";
            case 3: case 18: return "右转";
            case 4: case 19: case 32: case 33: return "直行+右转";
            case 5: case 20: return "左掉头";
            case 6: case 21: case 34: case 35: return "左转+右转";
            case 7: case 22: case 36: case 37: case 38: return "左转+直行+右转";
            case 8: case 23: return "右掉头";
            case 9: case 24: case 39: case 40: return "左掉头+直行";
            case 10: case 25: case 41: case 42: return "直行+右掉头";
            case 11: case 26: case 43: case 44: case 48: return "左转+左掉头";
            case 12: case 27: case 45: case 46: return "右转+右掉头";
            case 13: case 14: case 28: case 29: return "直行+扩展车道";
            case 47: return "左转+右掉头+扩展车道";
            case 62: case 85: return "特殊车道";
            case 89: return "无车道线";
            default: return "未知";
        }
    }
}
