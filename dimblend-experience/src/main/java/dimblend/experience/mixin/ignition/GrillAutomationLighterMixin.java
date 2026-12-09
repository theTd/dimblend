package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.cdg.LighterParity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static dimblend.experience.ignition.IgnitionTargets.FLINT_AND_STEEL;

@Mixin(targets = "cn.breezeth.kaleidoscope_grilling.GrillAutomationApi", remap = false)
abstract class GrillAutomationLighterMixin {
    @Unique
    private static final String DIMBLEND_IGNITE = "ignite(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;Z)"
            + "Lcn/breezeth/kaleidoscope_grilling/GrillAutomationApi$Result;";

    @ModifyExpressionValue(method = DIMBLEND_IGNITE, at = @At(value = "FIELD", target = FLINT_AND_STEEL),
            require = 1, allow = 1)
    private static Item dimblend$acceptLitLighter(Item flintAndSteel, Level level, BlockPos pos, ItemStack stack) {
        return LighterParity.isLitLighter(stack, level) ? stack.getItem() : flintAndSteel;
    }

    @Inject(method = DIMBLEND_IGNITE, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lcn/breezeth/kaleidoscope_grilling/GrillAutomationApi;success(I)Lcn/breezeth/kaleidoscope_grilling/GrillAutomationApi$Result;"),
            require = 1, allow = 1)
    private static void dimblend$chargeActorlessIgnition(Level level, BlockPos pos, ItemStack stack,
            LivingEntity actor, EquipmentSlot slot, boolean simulate, CallbackInfoReturnable<?> cir) {
        // The second success call is reached after lighting. The first is for an already lit grill.
        if (actor == null && !simulate && level instanceof ServerLevel serverLevel
                && (LighterParity.isLighter(stack) || stack.is(Items.FLINT_AND_STEEL) && !stack.isDamageableItem())) {
            stack.hurtAndBreak(1, serverLevel, (LivingEntity) null, item -> {});
        }
    }
}
