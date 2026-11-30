package dimblend.client.bandrift;

import com.mojang.blaze3d.vertex.PoseStack;
import dimblend.block.WarpGateBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.TheEndGatewayRenderer;
import net.minecraft.world.phys.Vec3;

/** Vanilla gateway fallback when the rift compositor does not own this seam. */
public final class WarpGateMembraneRenderer implements BlockEntityRenderer<WarpGateBlockEntity> {
    private final TheEndGatewayRenderer legacy;

    public WarpGateMembraneRenderer(BlockEntityRendererProvider.Context context) {
        this.legacy = new TheEndGatewayRenderer(context);
    }

    @Override
    public void render(WarpGateBlockEntity gate, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (!draws(gate)) {
            return;
        }
        this.legacy.render(gate, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
    }

    @Override
    public boolean shouldRender(WarpGateBlockEntity gate, Vec3 cameraPos) {
        if (BandRiftMode.current() == BandRiftMode.LEGACY) {
            return this.legacy.shouldRender(gate, cameraPos);
        }
        if (!draws(gate)) {
            return false;
        }
        // The gateway renderer's own predicate is a view-distance check (256 blocks); the
        // dispatcher frustum-culls the rest.
        return this.legacy.shouldRender(gate, cameraPos);
    }

    @Override
    public boolean shouldRenderOffScreen(WarpGateBlockEntity gate) {
        // Off-screen drawing exists for the vanilla gateway's beacon beam; a rift doorway that
        // only exists inside an aperture never needs it.
        return BandRiftMode.current() == BandRiftMode.LEGACY && this.legacy.shouldRenderOffScreen(gate);
    }

    /** Whether this cell's cube is part of the picture this frame. */
    private static boolean draws(WarpGateBlockEntity gate) {
        BandRiftMode mode = BandRiftMode.current();
        if (mode == BandRiftMode.LEGACY) {
            return true;
        }
        if (mode == BandRiftMode.MEMBRANE) {
            return false;
        }
        if (gate.getLevel() == null) {
            return false;
        }
        if (!VolumetricRiftState.active()) {
            // No shell this frame: the gate is simply the doorway in the wall.
            return true;
        }
        return gate.getBlockPos().getX() != VolumetricRiftState.slabX();
    }
}
