package dimblend.experience.mixin.client.compat.create;

import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 应力表 / 转速表单端半轴的 BER / 思索回退渲染（非 Flywheel 路径）。
 */
@Mixin(value = KineticBlockEntityRenderer.class, remap = false)
public abstract class GaugeRendererHalfShaftMixin {

    @Inject(
            method = "getRotatedModel(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)"
                    + "Lnet/createmod/catnip/render/SuperByteBuffer;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$renderGaugeHalfShaft(
            KineticBlockEntity be, BlockState state, CallbackInfoReturnable<SuperByteBuffer> cir) {
        if (be instanceof GaugeBlockEntity gauge) {
            Direction shaftDir = GaugeHalfShaftHelper.shaftDirectionOf(gauge);
            cir.setReturnValue(CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, state, shaftDir));
        }
    }
}
