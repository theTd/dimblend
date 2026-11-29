package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.compat.tacz.TaczReloadInspectClient;
import net.neoforged.neoforge.client.event.InputEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TACZ 换弹键「长按 = 检视 / 短按 = 换弹」（2026-11-29）。
 *
 * <p>TACZ 1.1.8 的 {@code com.tacz.guns.client.input.ReloadKey#onReloadPress} 在
 * {@code action == 1}（按下）时直接 {@code IClientPlayerGunOperator#reload()}。这里在 HEAD 把事件
 * 转给 {@link TaczReloadInspectClient}，需要接管时 {@code ci.cancel()}：
 * 按下被吞（不立刻换弹），松开时由状态机补发 {@code reload()} 或 {@code inspect()}。
 * 手柄 {@code onReloadControllerPress} 不改。</p>
 *
 * <p>{@code onReloadPress} 是 static 方法且只有一个 RETURN，{@code require = 1, allow = 1}。
 * 门控在 {@code DimBlendMixinPlugin}：{@code tacz} 到场且
 * {@code com.tacz.guns.client.input.ReloadKey} 类资源存在。</p>
 */
@Mixin(targets = "com.tacz.guns.client.input.ReloadKey", remap = false)
public abstract class TaczReloadKeyMixin {

    @Inject(method = "onReloadPress", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$longPressInspect(InputEvent.Key event, CallbackInfo ci) {
        if (TaczReloadInspectClient.handleKeyEvent(event)) {
            ci.cancel();
        }
    }
}
