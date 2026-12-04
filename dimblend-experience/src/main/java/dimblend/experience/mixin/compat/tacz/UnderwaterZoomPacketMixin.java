package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端拒绝水下持枪缩放。
 *
 * <p>目标是 {@code handle} 里 {@code enqueueWork} 的主线程 lambda（框架在主线程执行），
 * 不是包构造/解码路径；只在 {@code context.player()} 已可用后判断。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.network.message.ClientMessagePlayerZoom", remap = false)
public abstract class UnderwaterZoomPacketMixin {

    @Inject(
            method = "lambda$handle$0(Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$blockZoom(IPayloadContext context, CallbackInfo ci) {
        if (UnderwaterGunHands.isUnderwaterWithGun(context.player())) {
            ci.cancel();
        }
    }
}
