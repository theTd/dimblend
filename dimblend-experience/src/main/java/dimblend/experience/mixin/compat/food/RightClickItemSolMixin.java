package dimblend.experience.mixin.compat.food;

import dimblend.experience.food.SolFoodPolicy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 满饥饿度拦截入口 3：沉浸式进食「右键开始吃」的那一步（Batch 1212 / R1 #7）。
 *
 * <p>这个 mod 的吃法完全绕开原版：{@code GameplayEvents#onRightClickItem} 在客户端把
 * {@code PlayerInteractEvent.RightClickItem} 直接 {@code setCanceled(true)} 掉（所以
 * {@code Item#use} 和 {@code LivingEntity#startUsingItem} 上的两条 {@link SolFoodPolicy}
 * 拦截根本轮不到），再发 {@code AnimationPacket} 让服务端开始播进食动画。</p>
 *
 * <p>所以「开始吃之前」这一层必须在它的入口拦：HEAD 取消本条注入 = 不让它劫持这次右键。
 * 事件保持未取消，原版流程继续走到 {@code Item#use}，由
 * {@code SolFoodItemUseMixin} 按同一策略返回 {@code fail}——客户端既不播进食动画，
 * 也不会发任何进食包。服务端仍各有独立闸门（
 * {@code ImmersiveEatingSolBridge#finishUsing} 与 {@code ImmersiveBowlReturnMixin}），
 * 改过的客户端硬发包也吃不下去。</p>
 */
@Mixin(targets = "io.github.memorytoame.immersiveeating.neoforge.events.GameplayEvents", remap = false)
abstract class RightClickItemSolMixin {

    @Inject(method = "onRightClickItem", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockFullHungerStart(PlayerInteractEvent.RightClickItem event, CallbackInfo ci) {
        Player player = event.getEntity();
        if (SolFoodPolicy.shouldBlockEat(player.level(), player, player.getMainHandItem())) {
            ci.cancel();
        }
    }
}
