package dimblend.blocks.compat.rail;

/**
 * 列车加压管道的集中温控气体状态（仅强加载 Sable 载具生效）。
 */
public enum TrainTubeClimateMode {
    NONE(0),
    HOT(1),
    COLD(2),
    NEUTRALIZED(3);

    private final byte wireId;

    TrainTubeClimateMode(int wireId) {
        this.wireId = (byte) wireId;
    }

    public byte wireId() {
        return wireId;
    }

    public static TrainTubeClimateMode fromWireId(byte id) {
        return switch (id) {
            case 1 -> HOT;
            case 2 -> COLD;
            case 3 -> NEUTRALIZED;
            default -> NONE;
        };
    }

    public boolean carriesGas() {
        return this != NONE;
    }
}
