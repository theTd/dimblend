package dimblend.experience.mixin.compat.fluid;

import com.adonis.fluid.block.CopperSink.CopperSinkBlockEntity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dimblend.experience.compat.fluid.CopperSinkSettings;
import net.createmod.catnip.animation.LerpedFloat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CopperSinkBlockEntity.class)
public abstract class CopperSinkDisplayMixin {
    // 逐个方法钉死匹配数，不能合并成一个 require = 4：编译基线 2.1.4（CurseForge 8400173，
    // 整合包/开发夹具实际加载的就是它）的 addToGoggleTooltip 只调 1 次 isCopperSinkInfinite，
    // 而运行基线 2.0.1（fluid-2.0.1.jar）有 2 次。合并计数在 2.1.4 上恒为 (3/4) 直接崩构造。
    @ModifyExpressionValue(method = "onLoad",
            at = @At(value = "INVOKE", target = "Lcom/adonis/fluid/config/CFCommonConfig;isCopperSinkInfinite()Z"),
            require = 1, allow = 1)
    private boolean dimblend$gateInfiniteOnLoad(boolean original) {
        return CopperSinkSettings.infiniteAllowed(original);
    }

    @ModifyExpressionValue(method = "getFillState",
            at = @At(value = "INVOKE", target = "Lcom/adonis/fluid/config/CFCommonConfig;isCopperSinkInfinite()Z"),
            require = 1, allow = 1)
    private boolean dimblend$gateInfiniteFillState(boolean original) {
        return CopperSinkSettings.infiniteAllowed(original);
    }

    /** 2.0.1 的两条显示行各读一次；2.1.4 合并成一条，因此下限 1、上限 2。 */
    @ModifyExpressionValue(method = "addToGoggleTooltip",
            at = @At(value = "INVOKE", target = "Lcom/adonis/fluid/config/CFCommonConfig;isCopperSinkInfinite()Z"),
            require = 1, allow = 2)
    private boolean dimblend$gateInfiniteTooltip(boolean original) {
        return CopperSinkSettings.infiniteAllowed(original);
    }

    /** A live toggle must also update the client's interpolated water surface. */
    @Inject(method = "tick()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$refreshSurface(CallbackInfo ci) {
        CopperSinkBlockEntity self = (CopperSinkBlockEntity) (Object) this;
        if (self.getLevel() != null && self.getLevel().isClientSide && self.getFluidLevel() != null) {
            self.getFluidLevel().chase(self.getFillState(), 0.5, LerpedFloat.Chaser.EXP);
        }
    }
}
