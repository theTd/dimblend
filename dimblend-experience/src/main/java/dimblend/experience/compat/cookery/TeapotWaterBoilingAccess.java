package dimblend.experience.compat.cookery;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Duck interface implemented by {@code TeapotBlockEntityWaterBoilingMixin} so external helpers
 * (such as {@code CookeryCopperTapSupport}) and the other teapot mixins can read/write water
 * purity and boiling state without touching mixin package internals.
 */
public interface TeapotWaterBoilingAccess {

    int dimblend$getWaterPurity();

    void dimblend$setWaterPurity(int purity);

    void dimblend$setWaterPurityFromFluid(FluidStack stack);

    boolean dimblend$isBoilingWater();

    /** Whether plain water finished boiling ({@code status == 2}) and awaits pickup as a kettle. */
    boolean dimblend$isWaterBoiled();

    ResourceLocation dimblend$getTeapotFluidId();

    ItemStack dimblend$getTeapotInput();
}
