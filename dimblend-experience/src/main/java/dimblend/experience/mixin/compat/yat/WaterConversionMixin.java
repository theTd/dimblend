package dimblend.experience.mixin.compat.yat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.sable.SableWaterClear;
import dimblend.experience.compat.yat.WaterConversion;
import dimblend.experience.compat.yat.WaterConversionRules;
import dimblend.experience.compat.yat.WaterSourcePurityStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FlowingFluid.class)
public abstract class WaterConversionMixin {
    // Vanilla already checked fluid identity, wall and source. Never post the event twice.
    @WrapOperation(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/EventHooks;canCreateFluidSource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$count(Level level, BlockPos neighbor, BlockState state, Operation<Boolean> original,
            @Local(argsOnly = true) BlockPos target, @Share("votes") LocalIntRef votes) {
        boolean accepted = original.call(level, neighbor, state);
        if (accepted && !level.isClientSide && ((FlowingFluid) (Object) this).isSame(Fluids.WATER)
                && DirtyWaterCompat.purityAvailable() && !SableWaterClear.isInSablePlot(level, target)) {
            votes.set(WaterConversionRules.add(votes.get(), WaterSourcePurityStore.effective(level, neighbor)));
        }
        return accepted;
    }

    // j >= 2 (bytecode 124..127). Five is unreachable with four horizontal neighbors.
    // Continue into vanilla's falling/flowing branch, preserving the max amount.
    @ModifyExpressionValue(method = "getNewLiquid", at = @At(value = "CONSTANT", args = "intValue=2"),
            require = 1, allow = 1)
    private int dimblend$threshold(int threshold, @Share("votes") LocalIntRef votes) {
        return WaterConversionRules.result(votes.get()) == WaterConversionRules.BLOCK ? 5 : threshold;
    }

    @ModifyExpressionValue(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FlowingFluid;getSource(Z)Lnet/minecraft/world/level/material/FluidState;"),
            require = 1, allow = 1)
    private FluidState dimblend$remember(FluidState source, @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos, @Share("votes") LocalIntRef votes) {
        WaterConversion.remember(level, pos, WaterConversionRules.result(votes.get()));
        return source;
    }

    @WrapMethod(method = "tick", require = 1, allow = 1)
    private void dimblend$scope(Level level, BlockPos pos, FluidState state, Operation<Void> original) {
        if (level.isClientSide || !state.getType().isSame(Fluids.WATER) || !DirtyWaterCompat.purityAvailable()) {
            original.call(level, pos, state);
            return;
        }
        try (var ignored = new WaterConversion(level)) {
            original.call(level, pos, state);
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1, allow = 1)
    private boolean dimblend$place(Level level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original) {
        var tick = WaterSourcePurityStore.source(state.getFluidState()) ? WaterConversion.beginPlacement(level, pos) : null;
        try {
            return original.call(level, pos, state, flags);
        } finally {
            if (tick != null) tick.endPlacement();
        }
    }

    @WrapOperation(method = {"spread", "spreadToSides"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FlowingFluid;spreadTo(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)V"),
            require = 2, allow = 2)
    private void dimblend$spread(FlowingFluid fluid, LevelAccessor world, BlockPos pos, BlockState state,
            Direction direction, FluidState result, Operation<Void> original) {
        var tick = world instanceof Level level && WaterSourcePurityStore.source(result)
                ? WaterConversion.beginPlacement(level, pos) : null;
        try {
            original.call(fluid, world, pos, state, direction, result);
        } finally {
            if (tick != null) tick.endPlacement();
        }
    }
}
