package dimblend.experience.mixin.compat.cookery;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cookery.TeapotWaterPurityBridge;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Stamps YAT water purity onto the container returned by Kaleidoscope Cookery's
 * {@code FluidUtils#fillItem} (vanilla water buckets drop {@code FluidStack} components inside
 * {@code FluidBucketWrapper#fill}).
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.util.FluidUtils", remap = false)
public abstract class CookeryFluidUtilsPurityMixin {

    @WrapOperation(
            method = "lambda$fillItem$1(Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandlerItem;)Ljava/lang/Boolean;",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/ItemUtils;getItemToLivingEntity(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1, allow = 1)
    private static void dimblend$stampTeapotWaterContainer(
            LivingEntity entity, ItemStack stack, Operation<Void> original) {
        TeapotWaterPurityBridge.stampTakenContainer(stack);
        original.call(entity, stack);
    }
}
