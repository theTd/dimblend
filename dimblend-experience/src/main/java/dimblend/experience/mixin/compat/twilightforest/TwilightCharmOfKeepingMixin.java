package dimblend.experience.mixin.compat.twilightforest;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 停用暮色森林 4.8.3345 原版的保管符咒（Charm of Keeping I / II / III）死亡保留物品效果。
 *
 * <p>{@code CharmEvents#handleCharmOfKeeping} 只通过 {@code applyCharm} 消耗 3/2/1 级保管符咒并保存物品；
 * 该方法返回 {@code false} 后，保管符咒不再被暮色自身消耗或保物品，而同方法下半段的
 * {@code #twilightforest:kept_on_death} 标签物品保存以及后续的遗物匣（{@code stockKeepsakeCasket}）、
 * 生命符咒（{@code handleCharmOfLife}）均完全不受影响。新的经验 / 生命上限保护由
 * {@code BackpackTotemProtection} 统一接管。</p>
 */
@Mixin(targets = "twilightforest.events.CharmEvents", remap = false)
public abstract class TwilightCharmOfKeepingMixin {

    @Inject(method = "applyCharm", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$disableVanillaCharmOfKeeping(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
