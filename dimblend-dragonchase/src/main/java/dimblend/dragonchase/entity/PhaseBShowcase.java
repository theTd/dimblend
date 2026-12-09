package dimblend.dragonchase.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Timing and geometry of the Phase B introduction. */
public final class PhaseBShowcase {
    static final int RETREAT_TICKS = 60;
    private static final int HEAD_RAISED_TICK = 80;
    private static final int LOWER_START_TICK = 104;
    static final int DURATION_TICKS = 120;
    static final int FIREBALL_TRAVEL_TICKS = 14;

    static Vec3 retreatOffset(Vec3 startOffset, Vec3 relativeVelocity, int tick) {
        double t = Mth.clamp((double) tick / RETREAT_TICKS, 0.0D, 1.0D);
        double remaining = 1.0D - t;
        // Cubic Hermite: inherit the initial velocity and reach the moving station at rest
        // relative to it. The last approach tick is exactly at the station.
        return startOffset.scale(1.0D - smoothStep(t))
                .add(relativeVelocity.scale(RETREAT_TICKS * t * remaining * remaining));
    }

    static float headUp(int tick) {
        double raising = (double) (tick - RETREAT_TICKS) / (HEAD_RAISED_TICK - RETREAT_TICKS);
        double lowering = (double) (DURATION_TICKS - tick) / (DURATION_TICKS - LOWER_START_TICK);
        return (float) smoothStep(Mth.clamp(Math.min(raising, lowering), 0.0D, 1.0D));
    }

    static int shotIndex(int tick) {
        int age = tick - HEAD_RAISED_TICK;
        return age >= 0 && tick < LOWER_START_TICK && age % 3 == 0 ? age / 3 : -1;
    }

    /** Vanilla uses independent X rotations for each segment and for the head. */
    public static float headPartOffset(int part) {
        return switch (part) {
            case 0, 1, 2, 3, 4 -> -2.4F * (part + 1);
            case 6 -> -12.0F;
            default -> 0.0F;
        };
    }

    private static double smoothStep(double t) {
        return t * t * (3.0D - 2.0D * t);
    }

    private PhaseBShowcase() {
    }
}
