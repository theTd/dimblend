package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * 主手枪在水下被隐藏时，跳过 TaCZ 对左键方块的取消。
 *
 * <p>TaCZ 该 handler 读的是 {@code getItemInHand(MAIN_HAND)}，本来就会被
 * {@code UnderwaterHandViewMixin} 投影成空手；这里再显式跳过，保证事件总线顺序变化时语义不翻。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.event.PreventGunClick", remap = false)
public abstract class UnderwaterGunBlockClickMixin {

    @Inject(
            method = "onLeftClickBlock(Lnet/neoforged/neoforge/event/entity/player/"
                    + "PlayerInteractEvent$LeftClickBlock;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$skipGunClickCancel(PlayerInteractEvent.LeftClickBlock event, CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(event.getEntity())) {
            ci.cancel();
        }
    }
}
