package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端拒绝水下持枪的拔枪动作。
 *
 * <p>该包的主线程 lambda 直接从 {@code inventory.getItem(selected)} 取原始栈喂给
 * {@code draw()}，绕过了 {@code getItemInHand} 投影，因此必须整段拒绝。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.network.message.ClientMessagePlayerDrawGun", remap = false)
public abstract class UnderwaterDrawGunPacketMixin {

    @Inject(
            method = "lambda$handle$1(Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$blockDrawGun(IPayloadContext context, CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(context.player())) {
            ci.cancel();
        }
    }
}
