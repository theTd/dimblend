package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * 水下持枪时跳过 TaCZ 客户端对左键/右键的取消。
 *
 * <p>TaCZ 这个 handler 读 {@code player.getItemInHand(MAIN_HAND)} 后把事件取消；
 * 水下空手视图下它本来就读到 EMPTY，这里显式 HEAD 取消，确保客户端仍走原版
 * attack/use 链，门、箱子、实体交互都按空手处理。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.event.ClientPreventGunClick", remap = false)
public abstract class UnderwaterGunClickMixin {

    @Inject(
            method = "onClickInput(Lnet/neoforged/neoforge/client/event/"
                    + "InputEvent$InteractionKeyMappingTriggered;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$skipGunClickCancel(InputEvent.InteractionKeyMappingTriggered event, CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(Minecraft.getInstance().player)) {
            ci.cancel();
        }
    }
}
