package dimblend.experience.compat.yat;

import dev.minhnh.yetanotherthirst.core.purity.WaterPurity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.material.Fluids;

/** The same BlockSource is passed to execute and consumeWithRemainder. */
public final class DispenserWaterSample implements AutoCloseable {
    private static final ThreadLocal<DispenserWaterSample> CURRENT = new ThreadLocal<>();
    private final DispenserWaterSample previous = CURRENT.get();
    private final BlockSource source;
    private final int purity;

    public DispenserWaterSample(BlockSource source) {
        this.source = source;
        BlockPos target = source.pos().relative(source.state().getValue(DispenserBlock.FACING));
        purity = source.level().getFluidState(target).getType().isSame(Fluids.WATER)
                ? WaterPurity.getBlockPurity(source.level(), target) : -1;
        CURRENT.set(this);
    }

    public static int purity(BlockSource source) {
        var sample = CURRENT.get();
        return sample != null && sample.source == source ? sample.purity : -1;
    }

    @Override
    public void close() {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}
