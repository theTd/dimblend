package dimblend.experience.mixin.compat.create;

import dimblend.experience.compat.create.ClutchCouplingAccessor;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * create_connected 反向离合器 BE 覆写了 {@code getRotationSpeedModifier}：
 * 拒绝耦合期间同样恒返回 0（字段与接口实现继承自 {@code ClutchBlockEntityMixin}）。
 * create_connected 不在编译期 classpath，故字符串目标 + {@code @Pseudo}，插件按
 * {@code isLoaded("create_connected") && classPresent(...)} 放行。
 */
@Pseudo
@Mixin(targets = "com.hlysine.create_connected.content.invertedclutch.InvertedClutchBlockEntity", remap = false)
public abstract class InvertedClutchBlockEntityMixin {

    @Inject(method = "getRotationSpeedModifier(Lnet/minecraft/core/Direction;)F",
            at = @At("TAIL"), cancellable = true, require = 1, allow = 1)
    private void dimblend$zeroModifierWhileRejected(Direction face, CallbackInfoReturnable<Float> cir) {
        if (((ClutchCouplingAccessor) (Object) this).dimblend$isCouplingRejected()) {
            cir.setReturnValue(0.0F);
        }
    }
}