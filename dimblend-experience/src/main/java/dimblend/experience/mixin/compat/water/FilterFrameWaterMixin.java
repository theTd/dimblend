package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minhnh.yetanotherthirst.core.block.FilterFrameBlockEntity;
import dimblend.experience.compat.water.FilterWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FilterFrameBlockEntity.class, remap = false)
public abstract class FilterFrameWaterMixin implements FilterWaterStatus {

    @Unique
    private final long[] dimblend$supplyTicks = {Long.MIN_VALUE, Long.MIN_VALUE};

    @Unique
    private final int[] dimblend$supplies = new int[2];

    @Unique
    private long dimblend$lastFilterTick = Long.MIN_VALUE;

    @Unique
    private int dimblend$filtered;

    @Unique
    private boolean dimblend$saturated;

    @Redirect(method = "doFilter", at = @At(value = "FIELD",
            target = "Ldev/minhnh/yetanotherthirst/core/thirst/ThirstConfig;FILTER_BASE_SPEED:I"),
            require = 1, allow = 1)
    private int dimblend$filterSpeed() {
        return WaterRules.FILTER_SPEED;
    }

    @WrapMethod(method = "doFilter", require = 1, allow = 1)
    private void dimblend$measureProcessing(Operation<Void> original) {
        FilterFrameBlockEntity filter = (FilterFrameBlockEntity) (Object) this;
        Level level = filter.getLevel();
        var input = filter.getInputTank();
        var output = filter.getOutputTank();
        FluidStack oldInput = input.getFluid();
        FluidStack normalized = WaterFluids.normalize(oldInput);
        if (normalized != oldInput) {
            input.setFluid(normalized);
            filter.setChanged();
        }

        long now = level.getGameTime();
        int before = input.getFluidAmount();
        original.call();

        int previous = (int) ((now - 1) & 1);
        int supply = dimblend$supplyTicks[previous] == now - 1 ? dimblend$supplies[previous] : 0;
        int justFiltered = before - input.getFluidAmount();
        // Join processing and inflow from the same tick regardless of the ticking order of the two BEs.
        boolean saturated = WaterRules.saturated(
                dimblend$lastFilterTick == now - 1 && justFiltered == WaterRules.FILTER_SPEED ? dimblend$filtered : 0,
                supply, output.getCapacity() - output.getFluidAmount(),
                FilterFrameBlockEntity.isClogged(filter.getFilterCore()));
        dimblend$filtered = justFiltered;
        dimblend$lastFilterTick = now;
        if (dimblend$saturated != saturated) {
            dimblend$saturated = saturated;
            var pos = filter.getBlockPos();
            var state = filter.getBlockState();
            level.sendBlockUpdated(pos, state, state, 2);
        }
    }

    @Override
    public void dimblend$recordWaterSupply(long tick, int amount) {
        int index = (int) (tick & 1);
        if (dimblend$supplyTicks[index] != tick) {
            dimblend$supplyTicks[index] = tick;
            dimblend$supplies[index] = 0;
        }
        dimblend$supplies[index] = Math.min(WaterRules.FILTER_SPEED + 1,
                dimblend$supplies[index] + Math.min(amount, WaterRules.FILTER_SPEED + 1));
    }

    @Override
    public boolean dimblend$isSaturated() {
        return dimblend$saturated;
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$loadStatus(CompoundTag tag, HolderLookup.Provider provider, CallbackInfo ci) {
        dimblend$saturated = tag.getBoolean("DimBlendFilterSaturated");
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$saveStatus(CompoundTag tag, HolderLookup.Provider provider, CallbackInfo ci) {
        if (dimblend$saturated) {
            tag.putBoolean("DimBlendFilterSaturated", true);
        }
    }
}
