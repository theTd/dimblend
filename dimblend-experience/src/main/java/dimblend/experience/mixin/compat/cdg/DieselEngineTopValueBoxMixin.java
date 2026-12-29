package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineValueBox;
import dimblend.experience.compat.cdg.SmallDieselTopInputRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 批次 1229 N2：水平小型柴油机顶部存在流体输入源时，顶部旋转方向设置框返回 {@code null}，
 * {@code ValueBoxTransform#shouldRender} 与 {@code testHit} 自动同步隐藏并禁止交互。
 */
@Mixin(DieselEngineValueBox.class)
public abstract class DieselEngineTopValueBoxMixin {

    @Inject(method = "getLocalOffset", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$hideWhenTopPipeConnected(
            LevelAccessor level, BlockPos pos, BlockState state, CallbackInfoReturnable<Vec3> cir) {
        if (SmallDieselTopInputRules.hasTopFluidSource(level, pos, state)) {
            cir.setReturnValue(null);
        }
    }
}
