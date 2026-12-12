package dimblend.experience.mixin;

import dimblend.experience.food.SolFoodPolicy;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 满饥饿度拦截入口 1：原版 {@code Item#use}。
 *
 * <p>{@code Item#use} 在 {@code canAlwaysEat} 为真且饱食度满时会 {@code startUsingItem}，
 * 这里在 HEAD 直接返回 {@code fail}（不是 PASS）——返回 PASS 会让上层继续尝试方块/副手，
 * 产生一次多余的手部挥动。只在受限集合命中且 {@code !player.canEat(false)} 时拦。</p>
 */
@Mixin(Item.class)
abstract class SolFoodItemUseMixin {

    @Inject(method = "use", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockFullHungerUse(Level level, Player player, InteractionHand hand,
                                             CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        ItemStack stack = player.getItemInHand(hand);
        if (SolFoodPolicy.shouldBlockEat(level, player, stack)) {
            cir.setReturnValue(InteractionResultHolder.fail(stack));
        }
    }
}
