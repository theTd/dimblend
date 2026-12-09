package dimblend.experience.mixin.compat.tavern;

import com.github.ysbbbbbb.kaleidoscopetavern.util.FluidUtils;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.tavern.BarrelWaterPurity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Restore the source barrel's purity on the filled item, including vanilla buckets. */
@Mixin(value = FluidUtils.class, remap = false)
public abstract class FluidUtilsPurityMixin {

    @WrapOperation(method = "lambda$fillItem$1",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopetavern/util/ItemUtils;getItemToLivingEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"),
            remap = false, require = 1, allow = 1)
    private static void dimblend$stampBarrelWaterContainer(LivingEntity entity, ItemStack stack,
            Operation<Void> original) {
        if (DirtyWaterCompat.purityAvailable()) {
            BarrelWaterPurity.stampContainer(stack);
        }
        original.call(entity, stack);
    }
}
