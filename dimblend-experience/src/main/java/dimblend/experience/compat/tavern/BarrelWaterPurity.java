package dimblend.experience.compat.tavern;

import dimblend.experience.compat.dirtywater.DirtyWaterPurity;
import dimblend.experience.compat.yat.WaterItemPurity;
import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

public final class BarrelWaterPurity {

    private static final ThreadLocal<Integer> TAKING_BARREL_WATER = new ThreadLocal<>();

    public static boolean isWater(FluidStack stack) {
        return !stack.isEmpty() && stack.is(Fluids.WATER);
    }

    public static void stampContainer(ItemStack stack) {
        Integer purity = TAKING_BARREL_WATER.get();
        if (purity != null && DirtyWaterPurity.isWaterContainer(stack)) {
            WaterItemPurity.write(stack, purity);
        }
    }

    public static Integer extractionPurity() {
        return TAKING_BARREL_WATER.get();
    }

    public static <T> T withinBarrelTake(int purity, Supplier<T> action) {
        Integer previous = TAKING_BARREL_WATER.get();
        TAKING_BARREL_WATER.set(purity);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                TAKING_BARREL_WATER.remove();
            } else {
                TAKING_BARREL_WATER.set(previous);
            }
        }
    }

    private BarrelWaterPurity() {
    }
}
