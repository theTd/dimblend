package dimblend.experience.mixin.client.compat.tacz;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.player.LocalPlayer;

/**
 * 水下持枪时拒绝客户端进入爬行；退出爬行（{@code false}）始终放行。
 *
 * <p>{@code LocalPlayerCrawl#crawl(true)} 会先写 {@code isCrawling=true} 再发包，服务端
 * {@code ClientMessagePlayerCrawl} 虽然已经会被拒绝，但客户端本地姿态会残留；因此在客户端
 * 入口也拦一次。入水边沿由 {@code UnderwaterGunClient} 调 {@code crawl(false)} 清掉旧状态。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerCrawl", remap = false)
public abstract class UnderwaterLocalCrawlMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Inject(method = "crawl(Z)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockCrawl(boolean crawl, CallbackInfo ci) {
        if (crawl && UnderwaterGunHands.isUnderwaterWithGun(this.player)) {
            ci.cancel();
        }
    }
}
