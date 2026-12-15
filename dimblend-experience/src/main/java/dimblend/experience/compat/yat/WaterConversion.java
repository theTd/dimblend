package dimblend.experience.compat.yat;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** getSpread evaluates several candidates before deciding which ones to place. Keep only
 * deviations, scoped to one fluid tick. Only the actual placement may consume a candidate. */
public final class WaterConversion implements AutoCloseable {
    private static final ThreadLocal<WaterConversion> ACTIVE = new ThreadLocal<>();
    private final WaterConversion previous = ACTIVE.get();
    private final Level level;
    private Map<Long, Integer> candidates;
    private long target;
    private int pending = WaterSourceOverrides.ABSENT;

    public WaterConversion(Level level) {
        this.level = level;
        ACTIVE.set(this);
    }

    public static void remember(Level level, BlockPos pos, int grade) {
        WaterConversion tick = ACTIVE.get();
        if (tick == null || tick.level != level || grade < 0 || grade == WaterSourcePurityStore.altitude(pos.getY())) {
            return;
        }
        if (tick.candidates == null) tick.candidates = new HashMap<>();
        tick.candidates.put(pos.asLong(), grade);
    }

    public static WaterConversion beginPlacement(Level level, BlockPos pos) {
        WaterConversion tick = ACTIVE.get();
        if (tick == null || tick.level != level || tick.candidates == null) return null;
        Integer grade = tick.candidates.remove(pos.asLong());
        if (grade == null) return null;
        tick.target = pos.asLong();
        tick.pending = grade;
        return tick;
    }

    public void endPlacement() {
        pending = WaterSourceOverrides.ABSENT;
    }

    static int consume(Level level, BlockPos pos) {
        WaterConversion tick = ACTIVE.get();
        if (tick == null || tick.level != level || tick.target != pos.asLong()) return WaterSourceOverrides.ABSENT;
        int grade = tick.pending;
        tick.endPlacement();
        return grade;
    }

    @Override
    public void close() {
        if (previous == null) ACTIVE.remove();
        else ACTIVE.set(previous);
    }
}
