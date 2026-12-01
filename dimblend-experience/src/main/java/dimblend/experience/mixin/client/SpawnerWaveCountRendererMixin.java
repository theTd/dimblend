package dimblend.experience.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dimblend.experience.mixin.BaseSpawnerNearPlayerAccess;
import dimblend.experience.spawner.SpawnerWaveRules;
import dimblend.experience.spawner.SpawnerWaveState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.SpawnerRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SpawnerRenderer.class)
public abstract class SpawnerWaveCountRendererMixin {

    @Shadow
    @Final
    private EntityRenderDispatcher entityRenderer;

    @Inject(
            method = "render(Lnet/minecraft/world/level/block/entity/SpawnerBlockEntity;F"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$renderWaveCount(SpawnerBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                                         MultiBufferSource bufferSource, int packedLight, int packedOverlay,
                                         CallbackInfo ci) {
        Level level = blockEntity.getLevel();
        BaseSpawner spawner = blockEntity.getSpawner();
        if (level == null || spawner == null) {
            return;
        }

        boolean nearPlayer = ((BaseSpawnerNearPlayerAccess) spawner).dimblend$isNearPlayer(level, blockEntity.getBlockPos());
        int waves = ((SpawnerWaveState) spawner).dimblend$spawnWaves();
        if (!SpawnerWaveRules.shouldShowRemainingWaves(nearPlayer, waves)) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        String text = String.valueOf(SpawnerWaveRules.remainingWaves(waves));
        int backgroundColor = (int) (minecraft.options.getBackgroundOpacity(0.25F) * 255.0F) << 24;

        poseStack.pushPose();
        try {
            poseStack.translate(0.5F, 1.5F, 0.5F);
            poseStack.mulPose(this.entityRenderer.cameraOrientation());
            poseStack.scale(0.03F, -0.03F, 0.03F);
            font.drawInBatch(text, -font.width(text) / 2.0F, -font.lineHeight / 2.0F, 0xFFFFFFFF, false,
                    poseStack.last().pose(), bufferSource, Font.DisplayMode.NORMAL, backgroundColor,
                    LightTexture.FULL_BRIGHT);
        } finally {
            poseStack.popPose();
        }
    }
}
