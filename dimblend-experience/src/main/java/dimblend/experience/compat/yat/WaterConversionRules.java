package dimblend.experience.compat.yat;

/** Low three bits record the grades present. Higher bits count accepted source events. */
public final class WaterConversionRules {
    public static final int NO_CONVERSION = -1;
    public static final int BLOCK = -2;

    public static int add(int votes, int grade) {
        return (votes + 8) | (1 << grade);
    }

    public static int result(int votes) {
        if ((votes >> 3) < 2) return NO_CONVERSION;
        return switch (votes & 7) {
            case 1 -> 0;
            case 2 -> 1;
            default -> BLOCK;
        };
    }

    private WaterConversionRules() {}
}
