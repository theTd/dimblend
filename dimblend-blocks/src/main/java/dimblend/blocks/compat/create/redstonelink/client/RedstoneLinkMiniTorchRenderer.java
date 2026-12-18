package dimblend.blocks.compat.create.redstonelink.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dimblend.blocks.DimBlendBlocks;
import dimblend.blocks.compat.create.redstonelink.MiniTorchCarrier;
import dimblend.blocks.compat.create.redstonelink.RedstoneLinkNotGateRules;
import dimblend.blocks.compat.create.redstonelink.RedstoneLinkNotGateRules.LampGeometry;
import dimblend.blocks.compat.create.redstonelink.RedstoneLinkNotGateRules.LampState;
import dimblend.blocks.compat.create.redstonelink.RedstoneLinkNotGateRules.UvRect;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;

/**
 * Draws the 3x3x2 mini torch indicator on a Create wireless redstone link whose block entity carries the
 * mini torch. The box is emitted in Create's model space and rotated around the block center with the exact
 * same quaternion as {@code BlockModelRotation.by(xRot, yRot)} (the blockstate rotations from
 * {@code RedstoneLinkGenerator}), so all six facings line up with the transceiver base.
 *
 * <p>Callers reach this only from {@code LinkRendererMiniTorchMixin} at the tail of
 * {@code LinkRenderer.renderOnBlockEntity}, which also covers contraption/blueprint previews and Sable
 * sublevels; blocks without a mini torch return immediately.</p>
 */
public final class RedstoneLinkMiniTorchRenderer {

    private static final float PIXELS_PER_BLOCK = 16.0F;
    private static final float DEG_TO_RAD = (float) (Math.PI / 180.0);

    public static void render(SmartBlockEntity be, PoseStack poseStack, MultiBufferSource buffer, int light,
            int overlay) {
        if (!(be instanceof RedstoneLinkBlockEntity link) || link.isRemoved()) {
            return;
        }
        if (!((MiniTorchCarrier) link).dimblend$hasMiniTorch()) {
            return;
        }
        BlockState state = link.getBlockState();
        if (!(state.getBlock() instanceof RedstoneLinkBlock)) {
            return;
        }
        Direction facing = state.getValue(RedstoneLinkBlock.FACING);
        LampState lamp = RedstoneLinkNotGateRules.lampState(state.getValue(RedstoneLinkBlock.RECEIVER),
                state.getValue(RedstoneLinkBlock.POWERED));
        LampGeometry geometry = RedstoneLinkNotGateRules.lampGeometry(facing);

        int packedLight = lamp.fullBright() ? LightTexture.FULL_BRIGHT : light;
        ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(DimBlendBlocks.MODID, lamp.texturePath());
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutout(texture));
        Quaternionf rotation = new Quaternionf().rotateYXZ(-geometry.yRot() * DEG_TO_RAD,
                -geometry.xRot() * DEG_TO_RAD, 0.0F);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        poseStack.mulPose(rotation);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        emitBox(poseStack, consumer, geometry, packedLight, overlay);
        poseStack.popPose();
    }

    private static void emitBox(PoseStack poseStack, VertexConsumer consumer, LampGeometry geometry, int light,
            int overlay) {
        PoseStack.Pose pose = poseStack.last();
        float[] bounds = new float[6];
        bounds[Direction.WEST.get3DDataValue()] = geometry.minX() / PIXELS_PER_BLOCK;
        bounds[Direction.EAST.get3DDataValue()] = geometry.maxX() / PIXELS_PER_BLOCK;
        bounds[Direction.DOWN.get3DDataValue()] = geometry.minY() / PIXELS_PER_BLOCK;
        bounds[Direction.UP.get3DDataValue()] = geometry.maxY() / PIXELS_PER_BLOCK;
        bounds[Direction.NORTH.get3DDataValue()] = geometry.minZ() / PIXELS_PER_BLOCK;
        bounds[Direction.SOUTH.get3DDataValue()] = geometry.maxZ() / PIXELS_PER_BLOCK;

        for (Direction face : Direction.values()) {
            UvRect uv = face == Direction.UP ? RedstoneLinkNotGateRules.LENS_UV
                    : face == Direction.DOWN ? RedstoneLinkNotGateRules.BASE_UV
                            : RedstoneLinkNotGateRules.SIDE_UV;
            float[] us = {uv.minU(), uv.minU(), uv.maxU(), uv.maxU()};
            float[] vs = {uv.minV(), uv.maxV(), uv.maxV(), uv.minV()};
            FaceInfo info = FaceInfo.fromFacing(face);
            for (int i = 0; i < 4; i++) {
                FaceInfo.VertexInfo vertex = info.getVertexInfo(i);
                consumer.addVertex(pose, bounds[vertex.xFace], bounds[vertex.yFace], bounds[vertex.zFace])
                        .setColor(255, 255, 255, 255)
                        .setUv(us[i], vs[i])
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(pose, face.getStepX(), face.getStepY(), face.getStepZ());
            }
        }
    }

    private RedstoneLinkMiniTorchRenderer() {
    }
}
