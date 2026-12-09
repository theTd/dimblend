package dimblend.blocks.compat.create.pullswitch.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.foundation.blockEntity.renderer.SmartBlockEntityRenderer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchBlock;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchBlockEntity;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitches;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public final class PullRingSwitchRenderer extends SmartBlockEntityRenderer<PullRingSwitchBlockEntity> {
    private static final PartialModel CHAIN = partial("chain");
    private static final PartialModel HANDLE = partial("handle");

    private PullRingSwitchRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(PullRingSwitchRenderer::registerRenderer);
    }

    private static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PullRingSwitches.BLOCK_ENTITY.get(), PullRingSwitchRenderer::new);
    }

    private static PartialModel partial(String name) {
        return PartialModel.of(ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID,
                "block/pull_ring_switch/" + name));
    }

    @Override
    protected void renderSafe(PullRingSwitchBlockEntity blockEntity, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int light, int overlay) {
        super.renderSafe(blockEntity, partialTick, poseStack, buffers, light, overlay);
        var state = blockEntity.getBlockState();
        var vertices = buffers.getBuffer(RenderType.cutout());
        float drop = blockEntity.getDrop(partialTick) * (-6.0F / 16);
        float yaw = -PullRingSwitchBlock.modelYaw(state) - (state.getValue(PullRingSwitchBlock.HANDLE_ROTATED) ? 90 : 0);

        poseStack.pushPose();
        poseStack.translate(0, drop, 0);
        CachedBuffers.partial(CHAIN, state).light(light).overlay(overlay).renderInto(poseStack, vertices);
        CachedBuffers.partial(HANDLE, state).center().rotateYDegrees(yaw).uncenter()
                .light(light).overlay(overlay).renderInto(poseStack, vertices);
        poseStack.popPose();
    }
}
