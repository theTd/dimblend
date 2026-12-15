package dimblend.dragonchase.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dimblend.dragonchase.entity.WorldCrystalPillars;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws a 50 %-thickness End Gateway purple beam over every live world crystal.
 *
 * <p>{@link BeaconRenderer#renderBeaconBeam} translates by {@code (+0.5, 0, +0.5)} to centre a
 * block-space beam ({@code BeaconRenderer.java:67}); subtract that here so the beam stands on the
 * crystal's exact position. Stage is {@code AFTER_ENTITIES}, where the event pose stack is the
 * identity camera-relative stack and the entity pass has already flushed its batches.
 */
public final class WorldCrystalPillarRenderer {
    private static final ResourceLocation BEAM_LOCATION =
            ResourceLocation.withDefaultNamespace("textures/entity/end_gateway_beam.png");

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        int[] ids = ClientWorldCrystalPillars.ids();
        if (ids.length == 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null
                || !level.dimension().location().equals(ClientWorldCrystalPillars.dimension())) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        int beamHeight = level.getMaxBuildHeight();
        int color = DyeColor.MAGENTA.getTextureDiffuseColor();
        boolean drew = false;
        for (int id : ids) {
            Entity entity = level.getEntity(id);
            if (!(entity instanceof EndCrystal crystal) || crystal.isRemoved()) {
                continue;
            }
            Vec3 pos = crystal.getPosition(partialTick);
            poseStack.pushPose();
            poseStack.translate(pos.x - camera.x - 0.5D, pos.y - camera.y, pos.z - camera.z - 0.5D);
            BeaconRenderer.renderBeaconBeam(poseStack, buffers, BEAM_LOCATION, partialTick, 1.0F,
                    level.getGameTime(), -beamHeight, beamHeight * 2, color,
                    WorldCrystalPillars.BEAM_RADIUS, WorldCrystalPillars.BEAM_GLOW_RADIUS);
            poseStack.popPose();
            drew = true;
        }
        if (drew) {
            buffers.endBatch(RenderType.beaconBeam(BEAM_LOCATION, false));
            buffers.endBatch(RenderType.beaconBeam(BEAM_LOCATION, true));
        }
    }

    private WorldCrystalPillarRenderer() {
    }
}
