package dimblend.experience.mixin.client.compat.tacz;

import dimblend.experience.client.compat.tacz.NonGunCrawlClientHelper;
import net.neoforged.neoforge.client.event.InputEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * TaCZ 趴下按键扩展：未持枪（空手/手持任意非枪物品）时同样响应原趴下键（含键盘与手柄，Batch 1231）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.input.CrawlKey", remap = false)
public abstract class CrawlKeyMixin {

    @Inject(
            method = "onCrawlPress(Lnet/neoforged/neoforge/client/event/InputEvent$Key;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$allowNonGunCrawlPress(InputEvent.Key event, CallbackInfo ci) {
        if (NonGunCrawlClientHelper.tryHandleKeyPress(event)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "onCrawlControllerPress(Z)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$allowNonGunControllerCrawl(boolean isPress, CallbackInfoReturnable<Boolean> cir) {
        Boolean handled = NonGunCrawlClientHelper.tryHandleControllerPress(isPress);
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }
}
