package dimblend.experience.ignition;

public final class IgnitionRules {
    public static final float MIN_EXPLOSION_RADIUS = 0.25F;
    public static final float MAX_EXPLOSION_RADIUS = 32.0F;

    private IgnitionRules() {}

    public static int flintCost(int damage, boolean infiniteMaterials) {
        return damage > 0 && !infiniteMaterials ? 1 : 0;
    }

    public static boolean canLightWithLighter(boolean openIgnited, int fuelMb, boolean flammable) {
        return openIgnited && fuelMb > 0 && flammable;
    }

    public static int remainingLighterFuel(int fuelMb, boolean infiniteMaterials) {
        return infiniteMaterials ? fuelMb : Math.max(0, fuelMb - 1);
    }

    public static float explosionRadius(int amountMb, float burnerStrength) {
        if (amountMb <= 0 || !(burnerStrength > 0.0F)) {
            return 0.0F;
        }
        float radius = 8.0F * (amountMb / 4000.0F) * burnerStrength;
        return Math.clamp(radius, MIN_EXPLOSION_RADIUS, MAX_EXPLOSION_RADIUS);
    }

    public static int directFuse(float radius) {
        return Math.max(10, Math.round(80.0F * (radius / 4.0F)));
    }

    public static int chainFuse(float radius, int tntChainFuse) {
        return Math.max(5, Math.round(tntChainFuse * (radius / 4.0F)));
    }
}
