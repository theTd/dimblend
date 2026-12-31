package dimblend.experience.mixin.client.compat.create;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import com.simibubi.create.content.kinetics.gauge.GaugeRenderer;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dimblend.experience.client.compat.create.EncasedCogwheelPartialModels;
import dimblend.experience.compat.create.GaugeHalfShaftHelper;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 速度表 / 应力表无转轴一侧安山机壳木板封堵补片的 BER / 思索回退渲染（非 Flywheel 路径，Batch 1231）。
 */
@Mixin(value = GaugeRenderer.class, remap = false)
public abstract class GaugeRendererCapMixin {

    @Inject(
            method = "renderSafe(Lcom/simibubi/create/content/kinetics/gauge/GaugeBlockEntity;"
                    + "FLcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$renderShaftCap(
            GaugeBlockEntity be, float partialTicks, PoseStack ms, MultiBufferSource buffer, int light, int overlay,
            CallbackInfo ci) {
        if (VisualizationManager.supportsVisualization(be.getLevel())) {
            return;
        }
        BlockState state = be.getBlockState();
        Direction capDir = GaugeHalfShaftHelper.shaftDirectionOf(be).getOpposite();
        CachedBuffers.partialFacing(EncasedCogwheelPartialModels.GAUGE_SHAFT_CAP, state, capDir)
                .light(light)
                .renderInto(ms, buffer.getBuffer(RenderType.solid()));
    }
}
