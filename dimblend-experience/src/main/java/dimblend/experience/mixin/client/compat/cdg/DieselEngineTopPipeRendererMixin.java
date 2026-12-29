package dimblend.experience.mixin.client.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.fluids.FluidTransportBehaviour.AttachmentTypes.ComponentPartials;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dimblend.experience.compat.cdg.SmallDieselTopInputRules;
import java.util.Map;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 批次 1229 N2：水平小型柴油机顶部存在流体输入源时，在顶部绘制 Create 原生管道接口与法兰，
 * 补齐机壳顶面（13px）至上方方块底面（16px）的 3px 缝隙。
 */
@Mixin(DieselEngineRenderer.class)
public abstract class DieselEngineTopPipeRendererMixin {

    @Inject(method = "renderSafe", at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$renderTopPipeEnd(
            DieselEngineBlockEntity be, float partialTicks, PoseStack ms,
            MultiBufferSource buffer, int light, int overlay, CallbackInfo ci) {
        Level level = be.getLevel();
        BlockState state = be.getBlockState();
        if (level == null || !SmallDieselTopInputRules.hasTopFluidSource(level, be.getBlockPos(), state)) {
            return;
        }
        Map<Direction, PartialModel> connMap = AllPartialModels.PIPE_ATTACHMENTS.get(ComponentPartials.CONNECTION);
        Map<Direction, PartialModel> rimMap = AllPartialModels.PIPE_ATTACHMENTS.get(ComponentPartials.RIM);
        if (connMap != null) {
            PartialModel conn = connMap.get(Direction.UP);
            if (conn != null) {
                CachedBuffers.partial(conn, state)
                        .light(light)
                        .renderInto(ms, buffer.getBuffer(RenderType.solid()));
            }
        }
        if (rimMap != null) {
            PartialModel rim = rimMap.get(Direction.UP);
            if (rim != null) {
                CachedBuffers.partial(rim, state)
                        .light(light)
                        .renderInto(ms, buffer.getBuffer(RenderType.solid()));
            }
        }
    }
}
