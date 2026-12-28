package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.transmission.ClutchBlockEntity;

import dimblend.experience.compat.create.ClutchCouplingAccessor;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 离合器 / 反向离合器转速匹配耦合状态字段（2026-12-28）：
 * {@code couplingRejected} / {@code rejectTicks} 由本 mixin 挂在 {@code ClutchBlockEntity} 上
 * （反向离合器 BE 继承它）；持久化 / 同步 / tick / 护目镜行统一由
 * {@code KineticBlockEntityClutchStateMixin} 在 KineticBlockEntity 层按接口判定处理。
 * 这里只拦 {@code ClutchBlockEntity#getRotationSpeedModifier}（拒绝期间恒 0）；
 * 反向离合器自己覆写的同名方法由 {@code InvertedClutchBlockEntityMixin} 处理。
 */
@Mixin(ClutchBlockEntity.class)
public abstract class ClutchBlockEntityMixin implements ClutchCouplingAccessor {

    @Unique
    private boolean dimblend$couplingRejected;

    @Unique
    private int dimblend$rejectTicks;

    @Override
    public boolean dimblend$isCouplingRejected() {
        return this.dimblend$couplingRejected;
    }

    @Override
    public void dimblend$setCouplingRejected(boolean rejected) {
        this.dimblend$couplingRejected = rejected;
    }

    @Override
    public int dimblend$getRejectTicks() {
        return this.dimblend$rejectTicks;
    }

    @Override
    public void dimblend$setRejectTicks(int ticks) {
        this.dimblend$rejectTicks = ticks;
    }

    @Inject(method = "getRotationSpeedModifier(Lnet/minecraft/core/Direction;)F",
            at = @At("TAIL"), cancellable = true, require = 1, allow = 1)
    private void dimblend$zeroModifierWhileRejected(Direction face, CallbackInfoReturnable<Float> cir) {
        if (this.dimblend$couplingRejected) {
            cir.setReturnValue(0.0F);
        }
    }
}