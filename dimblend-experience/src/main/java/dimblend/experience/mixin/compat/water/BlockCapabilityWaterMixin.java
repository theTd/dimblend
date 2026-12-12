package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.water.AutomationItems;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.water.WaterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = BlockCapability.class, remap = false)
public abstract class BlockCapabilityWaterMixin {

    @ModifyReturnValue(method = "getCapability", at = @At("RETURN"), require = 2, allow = 2)
    private Object dimblend$guardStorageOutput(Object result, Level level, BlockPos pos, BlockState state,
            BlockEntity blockEntity, Object context) {
        if ((Object) this == Capabilities.ItemHandler.BLOCK && result instanceof IItemHandler inventory) {
            return AutomationItems.guard(inventory);
        }
        if ((Object) this != Capabilities.FluidHandler.BLOCK || !(result instanceof IFluidHandler handler)) {
            return result;
        }
        BlockState target = state == null ? level.getBlockState(pos) : state;
        ResourceLocation block = WaterFluids.blockId(target);
        // Create checks for CreativeSmartFluidTank before setting or clearing its fluid from a bucket.
        // Wrapping the capability would hide that runtime type and disable both interactions.
        // The same exemption is what lets pipes and pumps drain a dirty tank or hose at all.
        return WaterRules.allowsDirtyStorageOutput(block) || WaterFluids.isWaterSource(block)
                ? result : WaterFluids.storage(handler);
    }
}
