package dimblend.experience.mixin.compat.water;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import dimblend.experience.compat.water.WaterItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ArmBlockEntity.class, remap = false)
public abstract class ArmWaterMixin {

    @WrapOperation(method = "getDistributableAmount", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmInteractionPoint;extract(Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmBlockEntity;IZ)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$testPickup(ArmInteractionPoint point, ArmBlockEntity arm, int slot, boolean simulate,
            Operation<ItemStack> original) {
        ItemStack offered = original.call(point, arm, slot, simulate);
        return WaterItems.dirty(offered) ? ItemStack.EMPTY : offered;
    }

    @WrapOperation(method = "depositItem", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmInteractionPoint;insert(Lcom/simibubi/create/content/kinetics/mechanicalArm/ArmBlockEntity;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$refuseLegacyDeposit(ArmInteractionPoint point, ArmBlockEntity arm, ItemStack stack,
            boolean simulate, Operation<ItemStack> original) {
        return WaterItems.dirty(stack) ? stack : original.call(point, arm, stack, simulate);
    }
}
