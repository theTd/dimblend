package dimblend.client.bandrift;

import com.mojang.blaze3d.vertex.PoseStack;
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
 * <h2>RIFT: the doorway is a real end gateway</h2>
 * <p>D1 hands the doorway back to the vanilla {@link TheEndGatewayRenderer}: the cell's four
 * {@code ±X} faces draw {@code RenderType.endGateway()} (the End sky starfield), so looking through
 * the aperture at a boundary column shows a starfield doorway instead of the reported
 * {@code Invalid face} storm and the white face. The {@code ±Y/±Z} faces between two gate cells are
 * culled by {@code TheEndGatewayBlockEntity#shouldRenderFace}, which is why the column renders as
 * one coherent opening instead of 293 separate cubes with internal walls.</p>
 *
 * <p><b>Gated by the aperture, not by the mode.</b> {@link #shouldRender} asks
 * {@link VolumetricRiftState#reveals}: outside the hole the gate cube is exactly coplanar with the
 * mirage tableau that paints the seam, and being drawn later it would win the {@code LEQUAL} depth
 * test and paint starfield over the landscape. Inside the hole nothing has written depth (the near
 * pass discarded the wall, the mirage discarded its aperture disc), so the starfield lands where it
 * belongs. When no shell is active at all — far from any seam, or the mirage has not arrived — the
 * cell is a plain doorway in the wall and is drawn unconditionally.</p>
 *
 * <h2>LEGACY / MEMBRANE</h2>
 * <p>{@link BandRiftMode#LEGACY} hands everything, predicates included, to the vanilla renderer,
 * which is how the pre-PoC client looked. {@link BandRiftMode#MEMBRANE} still draws nothing: the
 * Phase-1 membrane paints the whole seam itself, and 293 cube draws behind an opaque curtain would
 * be pure waste.</p>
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
        if (BandRiftMode.current() == BandRiftMode.LEGACY) {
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
        return BandRiftMode.current() == BandRiftMode.LEGACY && this.legacy.shouldRenderOffScreen(gate);
    }

    /** Whether this cell's cube is part of the picture this frame. */
    private static boolean draws(WarpGateBlockEntity gate, Vec3 camera) {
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
        BlockPos pos = gate.getBlockPos();
        return VolumetricRiftState.reveals(camera.x, camera.y, camera.z,
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }
}
