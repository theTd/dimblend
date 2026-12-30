package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.base.DirectionalAxisKineticBlock;
import com.simibubi.create.content.kinetics.gauge.GaugeBlock;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 覆写 {@link GaugeBlock} 从父类 {@link DirectionalAxisKineticBlock} 继承的 {@code hasShaftTowards}：
 * 应力表与转速表仅在一端露出转轴、接入动力，另一端不连接。
 */
@Mixin(value = DirectionalAxisKineticBlock.class, remap = false)
public abstract class DirectionalAxisGaugeShaftMixin {

    @Inject(
            method = "hasShaftTowards(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$singleEndGaugeShaft(
            LevelReader world, BlockPos pos, BlockState state, Direction face,
            CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof GaugeBlock) {
            cir.setReturnValue(GaugeHalfShaftHelper.hasShaftTowards(world, pos, state, face));
        }
    }
}
