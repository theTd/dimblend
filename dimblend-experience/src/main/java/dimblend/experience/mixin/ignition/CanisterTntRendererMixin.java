package dimblend.experience.mixin.ignition;

import com.jesz.createdieselgenerators.content.canister.CanisterBlock;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TntRenderer.class)
abstract class CanisterTntRendererMixin {
    @WrapOperation(method = "render(Lnet/minecraft/world/entity/item/PrimedTnt;FFLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/TntMinecartRenderer;"
                    + "renderWhiteSolidBlock(Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;IZ)V"),
            require = 1, allow = 1)
    private void dimblend$renderEnchantedCanister(BlockRenderDispatcher dispatcher, BlockState state,
            PoseStack pose, MultiBufferSource buffer, int light, boolean flash, Operation<Void> original) {
        if (!(state.getBlock() instanceof CanisterBlock) || !state.getValue(CanisterBlock.ENCHANTED)) {
            original.call(dispatcher, state, pose, buffer, light, flash);
            return;
        }
        // CDG uses a block entity renderer for enchanted canisters. Render its baked model and
        // glint directly so the TNT renderer can keep the real state, scale and flashing overlay.
        int overlay = flash ? OverlayTexture.pack(OverlayTexture.u(1.0F), 10) : OverlayTexture.NO_OVERLAY;
        var model = dispatcher.getBlockModel(state);
        var renderer = dispatcher.getModelRenderer();
        renderer.renderModel(pose.last(), buffer.getBuffer(RenderType.cutout()),
                state, model, 1.0F, 1.0F, 1.0F, light, overlay);
        renderer.renderModel(pose.last(), buffer.getBuffer(RenderType.glint()),
                state, model, 1.0F, 1.0F, 1.0F, light, overlay);
    }
}
