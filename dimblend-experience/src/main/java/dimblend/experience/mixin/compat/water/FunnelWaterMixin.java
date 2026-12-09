package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import com.simibubi.create.foundation.item.ItemHelper.ExtractionCountMode;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FunnelBlockEntity.class, remap = false)
public abstract class FunnelWaterMixin {

    @WrapOperation(method = "activateExtractor", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/foundation/blockEntity/behaviour/inventory/InvManipulationBehaviour;extract(Lcom/simibubi/create/foundation/item/ItemHelper$ExtractionCountMode;I)Lnet/minecraft/world/item/ItemStack;",
            ordinal = 0), require = 1, allow = 1)
    private ItemStack dimblend$testExtraction(InvManipulationBehaviour behaviour, ExtractionCountMode mode, int amount,
            Operation<ItemStack> original) {
        ItemStack offered = original.call(behaviour, mode, amount);
        return WaterItems.dirty(offered) ? ItemStack.EMPTY : offered;
    }
}
