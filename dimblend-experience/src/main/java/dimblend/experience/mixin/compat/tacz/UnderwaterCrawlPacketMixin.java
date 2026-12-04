package dimblend.experience.mixin.compat.tacz;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端拒绝水下持枪"进入爬行"；{@code isCrawl == false}（退出爬行）始终放行。
 *
 * <p>包里只有一个 private final boolean，编译期不能引用 TaCZ 类，故第二个参数用
 * {@code @Coerce Object}，运行时按描述符强转，再用反射读字段。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.network.message.ClientMessagePlayerCrawl", remap = false)
public abstract class UnderwaterCrawlPacketMixin {

    @Inject(
            method = "lambda$handle$1(Lnet/neoforged/neoforge/network/handling/IPayloadContext;"
                    + "Lcom/tacz/guns/network/message/ClientMessagePlayerCrawl;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private static void dimblend$blockCrawl(IPayloadContext context, @Coerce Object message, CallbackInfo ci) {
        if (UnderwaterGunHands.crawlRequest(message)
                && UnderwaterGunHands.isUnderwaterWithGun(context.player())) {
            ci.cancel();
        }
    }
}
