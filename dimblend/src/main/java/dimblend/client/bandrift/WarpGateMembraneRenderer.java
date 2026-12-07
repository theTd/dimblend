package dimblend.client.bandrift;

import com.mojang.blaze3d.vertex.PoseStack;
import dimblend.api.BandRiftVisualTuning;
import dimblend.block.WarpGateBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.TheEndGatewayRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Block-entity renderer for the restored {@code warp_gate} column (one cell per point of the vault
 * cross-section, 293 at the default vault).
 *
 * <h2>The doorway is a real end gateway</h2>
 * <p>The cell's four {@code ±X} faces draw {@code RenderType.endGateway()} (the End sky starfield),
 * so looking through the aperture at a boundary column shows a starfield doorway. The
 * {@code ±Y/±Z} faces between two gate cells are culled by
 * {@code TheEndGatewayBlockEntity#shouldRenderFace}, which is why the column renders as one
 * coherent opening instead of 293 separate cubes with internal walls.</p>
 *
 * <p><b>Gated by the aperture, not by the mode.</b> {@link #shouldRender} asks
 * {@link VolumetricRiftState#reveals}: outside the hole the gate cube is exactly coplanar with the
 * far tableau that paints the seam, and being drawn later it would win the {@code LEQUAL} depth test
 * and paint starfield over the landscape. Inside the hole nothing has written depth (the near pass
 * discarded the wall, the mirage discarded its aperture disc), so the starfield lands where it
 * belongs. When no shell is published at all — far from any seam — the cell is a plain doorway in
 * the wall and is drawn unconditionally.</p>
 *
 * <p><b>MEMBRANE has its own shell.</b> The Phase-1 fallback publishes the same curtain/near-opening
 * uniforms through {@link VolumetricRiftState#hasShell}, so its doorway is culled against the hole
 * the membrane actually tears instead of depending on S2 being active. Without that the fallback
 * would either draw 293 cubes behind an opaque curtain or show no starfield at all.</p>
 *
 * <h2>Visual off = LEGACY</h2>
 * <p>When {@link BandRiftVisualTuning#enabled()} is false the whole rift visual is off, so this
 * renderer hands every predicate and every draw back to the vanilla renderer — including the
 * beacon beam — exactly like {@link BandRiftMode#LEGACY}. The mode enum itself is never rewritten.</p>
 */
public final class WarpGateMembraneRenderer implements BlockEntityRenderer<WarpGateBlockEntity> {
    private final TheEndGatewayRenderer legacy;

    public WarpGateMembraneRenderer(BlockEntityRendererProvider.Context context) {
        this.legacy = new TheEndGatewayRenderer(context);
    }

    @Override
    public void render(WarpGateBlockEntity gate, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (!draws(gate, Minecraft.getInstance().gameRenderer.getMainCamera().getPosition())) {
            return;
        }
        this.legacy.render(gate, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
    }

    @Override
    public boolean shouldRender(WarpGateBlockEntity gate, Vec3 cameraPos) {
        if (wantsLegacy()) {
            return this.legacy.shouldRender(gate, cameraPos);
        }
        if (!draws(gate, cameraPos)) {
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
        return wantsLegacy() && this.legacy.shouldRenderOffScreen(gate);
    }

    /** True when the custom compositor owns nothing this frame and vanilla must draw it all. */
    private static boolean wantsLegacy() {
        return BandRiftMode.current() == BandRiftMode.LEGACY || !BandRiftVisualTuning.enabled();
    }

    /** Whether this cell's cube is part of the picture this frame. */
    private static boolean draws(WarpGateBlockEntity gate, Vec3 camera) {
        if (wantsLegacy()) {
            return true;
        }
        if (gate.getLevel() == null) {
            return false;
        }
        if (!VolumetricRiftState.hasShell()) {
            // No shell this frame: the gate is simply the doorway in the wall.
            return true;
        }
        BlockPos pos = gate.getBlockPos();
        if (pos.getX() != VolumetricRiftState.slabX()) {
            // Another seam's column: this compositor paints one seam, so leave every other column
            // as the plain doorway it has always been.
            return true;
        }
        return VolumetricRiftState.reveals(camera.x, camera.y, camera.z,
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }
}
