package dimblend.blocks.mixin.compat.create;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.redstone.link.LinkRenderer;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dimblend.blocks.compat.create.redstonelink.client.RedstoneLinkMiniTorchRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-only hook on Create's {@code LinkRenderer.renderOnBlockEntity}: draws the mini torch indicator before
 * Create's frequency-slot items and distance early-return. {@code @At("HEAD")} keeps the lamp visible beyond
 * Create's {@code filterItemRenderDistance} (default 10 blocks) and on Sable sublevels whose block-entity
 * positions are in plot coordinates. This keeps Create's existing block entity renderer intact; a no-op when
 * the block entity has no mini torch.
 */
@Mixin(value = LinkRenderer.class, remap = false)
public abstract class LinkRendererMiniTorchMixin {

    @Inject(method = "renderOnBlockEntity", at = @At("HEAD"), require = 1, allow = 1, remap = false)
    private static void dimblend$renderMiniTorch(SmartBlockEntity be, float partialTicks, PoseStack poseStack,
            MultiBufferSource buffer, int light, int overlay, CallbackInfo ci) {
        RedstoneLinkMiniTorchRenderer.render(be, poseStack, buffer, light, overlay);
    }
}
