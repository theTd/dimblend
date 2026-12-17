package dimblend.experience.compat.cookery;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Duck interface implemented by {@code TeapotBlockEntityWaterBoilingMixin} so external helpers
 * (such as {@code CookeryCopperTapSupport}) can pass water purity into a teapot without touching
 * mixin package internals.
 */
public interface TeapotWaterBoilingAccess {

    int dimblend$getWaterPurity();

    void dimblend$setWaterPurity(int purity);

    void dimblend$setWaterPurityFromFluid(FluidStack stack);

    boolean dimblend$isBoilingWater();

    ResourceLocation dimblend$getTeapotFluidId();

    ItemStack dimblend$getTeapotInput();
}
