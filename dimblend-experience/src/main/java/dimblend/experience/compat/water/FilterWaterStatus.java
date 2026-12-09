package dimblend.experience.compat.water;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

public interface FilterWaterStatus {

    void dimblend$recordWaterSupply(long tick, int amount);

    boolean dimblend$isSaturated();

    static void record(Level level, BlockPos pos, int amount) {
        if (amount > 0 && !level.isClientSide && level.isLoaded(pos)
                && level.getBlockEntity(pos) instanceof FilterWaterStatus status) {
            status.dimblend$recordWaterSupply(level.getGameTime(), amount);
        }
    }
}
