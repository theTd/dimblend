package dimblend.experience.mixin.ignition;

import dimblend.experience.compat.cdg.LighterParity;
import dimblend.experience.ignition.FlintAndSteelRules;
import dimblend.experience.ignition.IgnitionRules;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

@Mixin(ItemStack.class)
abstract class ItemStackIgnitionMixin {
    @Inject(method = "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$consumeIgniter(int damage, ServerLevel level, LivingEntity actor, Consumer<Item> onBreak,
                                         CallbackInfo ci) {
        ItemStack stack = (ItemStack) (Object) this;
        if (damage <= 0) {
            return;
        }
        if (stack.is(Items.FLINT_AND_STEEL) && !stack.isDamageableItem()) {
            int cost = IgnitionRules.flintCost(damage, FlintAndSteelRules.hasInfiniteMaterials(actor));
            if (cost != 0) {
                Item item = stack.getItem();
                stack.shrink(cost);
                if (stack.isEmpty()) {
                    onBreak.accept(item);
                }
            }
            ci.cancel();
        } else if (LighterParity.isLighter(stack)) {
            LighterParity.consumeIgniteFuel(stack, level, actor);
            ci.cancel();
        }
    }

    @Inject(method = "set(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private <T> void dimblend$blockFlintComponents(DataComponentType<? super T> type, T value, CallbackInfoReturnable<T> cir) {
        if ((type == DataComponents.ENCHANTMENTS || type == DataComponents.DAMAGE || type == DataComponents.MAX_DAMAGE)
                && FlintAndSteelRules.blocksEnchantments((ItemStack) (Object) this)) {
            cir.setReturnValue(null);
        }
    }
}
