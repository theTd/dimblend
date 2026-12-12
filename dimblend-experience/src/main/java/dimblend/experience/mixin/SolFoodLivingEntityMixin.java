package dimblend.experience.mixin;

import dimblend.experience.food.SolFoodPolicy;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 满饥饿度拦截入口 2：{@code LivingEntity#startUsingItem}。
 *
 * <p>森罗烤串盘、部分自定义物品在自己的 {@code use} 里直接调 {@code startUsingItem}，
 * 绕过原版 {@code canAlwaysEat} 分支；{@code DeepslateCakeSliceItem} 这类自定义
 * {@code use} 也会走到这里。客户端与服务端都会调用，双端拦下后不会出现
 * 「客户端先吃掉、服务端拒绝」的预测不同步。</p>
 */
@Mixin(LivingEntity.class)
abstract class SolFoodLivingEntityMixin {

    @Inject(method = "startUsingItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockFullHungerStartUsing(InteractionHand hand, CallbackInfo ci) {
        if ((Object) this instanceof Player player
                && SolFoodPolicy.shouldBlockEat(player.level(), player, player.getItemInHand(hand))) {
            ci.cancel();
        }
    }
}
