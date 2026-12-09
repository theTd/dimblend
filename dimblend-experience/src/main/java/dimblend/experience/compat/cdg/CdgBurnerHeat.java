package dimblend.experience.compat.cdg;

public final class CdgBurnerHeat {
    private CdgBurnerHeat() {}

    public static float effectiveValve(float valve, float redstoneBoost) {
        return valve;
    }

    public static float maxValveHeat(float burnerStrength) {
        return 2.0F * burnerStrength;
    }
}
