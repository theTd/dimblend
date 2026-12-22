package dimblend.experience.mixin.compat.cookery;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Suppresses Kaleidoscope Cookery's separate steamer base model ({@code has_base=true} visuals).
 *
 * <p>Cookery 1.4.1's {@code SteamerBlock#shouldHasBase(LevelAccessor, BlockPos)} returns
 * {@code true} when no stove sits underneath, which makes the steamer render with its full
 * {@code steamer_*_base} models. DimBlend cooks steamers on the integrated steamer campfire stove,
 * which already models its own campfire base, iron grate and stockpot, so the extra base must never
 * appear. Returning {@code false} unconditionally keeps every steamer on the light
 * {@code steamer_full}/{@code steamer_half} (+ lid) models.</p>
 *
 * <p>Targeted by string so this class never references cookery types directly (safe when the mod
 * is absent; gated in {@code DimBlendMixinPlugin}). The handler is a private instance method and
 * {@code require = 1, allow = 1} pins the single private {@code shouldHasBase} target.</p>
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock", remap = false)
public abstract class SteamerBlockNoBaseMixin {

    @Inject(
            method = "shouldHasBase(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$suppressBaseModel(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}