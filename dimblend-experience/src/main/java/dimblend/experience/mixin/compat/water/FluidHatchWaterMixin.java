package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterItems;
import dimblend.experience.compat.water.WaterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "plus.dragons.createdragonsplus.common.fluids.hatch.FluidHatchBlock", remap = false)
public abstract class FluidHatchWaterMixin {

    @WrapOperation(method = "useItemOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getCapability(Lnet/neoforged/neoforge/capabilities/BlockCapability;Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 1, allow = 1)
    private Object dimblend$addressInputSide(Level world, BlockCapability<?, ?> capability, BlockPos attached,
            Object side, Operation<Object> original, ItemStack stack, BlockState state, Level level,
            BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!WaterItems.dirty(stack)) {
            return original.call(world, capability, attached, side);
        }
        var target = WaterFluids.blockId(level.getBlockState(attached));
        if (!player.hasInfiniteMaterials() && !WaterRules.acceptsDirtyPipeWater(target)) {
            WaterItems.reject(player);
            return null;
        }
        if (WaterRules.FILTER_FRAME.equals(target) || WaterRules.ITEM_DRAIN.equals(target)) {
            Direction input = state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
            return original.call(world, capability, attached, input);
        }
        return original.call(world, capability, attached, side);
    }

    @WrapOperation(method = "tryEmptyItem", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;fill(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)I",
            ordinal = 0), require = 1, allow = 1)
    private int dimblend$preserveCleanWater(IFluidHandler tank, FluidStack incoming, IFluidHandler.FluidAction action,
            Operation<Integer> original, @Local(argsOnly = true) Player player, @Local(argsOnly = true) BlockEntity target) {
        // YAT blends water across purities. Stop the hatch's initial simulation before it can consume the bucket.
        if (WaterFluids.dirty(incoming) && !player.hasInfiniteMaterials()
                && WaterRules.preservesCleanTankAtHatch(WaterFluids.blockId(target.getBlockState()))) {
            FluidStack stored = tank.getFluidInTank(0);
            if (stored.is(Fluids.WATER) && !WaterFluids.dirty(stored)) {
                return 0;
            }
        }
        return original.call(tank, incoming, action);
    }
}
