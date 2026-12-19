package dimblend.experience.mixin.compat.starlight.alloyfurnace;

import cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity;
import cn.leolezury.eternalstarlight.common.client.renderer.blockentity.AlloyFurnaceRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoAccess;
import dimblend.experience.compat.starlight.alloyfurnace.client.AlloyFurnaceAutoClientVisuals;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 合金炉 BER 蓝焰（仅 {@code "client"} mixin 列表）：自动模式停机冷却（{@code stopped}）且当前未点燃时，
 * 在 ES {@code render} 的 {@code stack.popPose()} 之前（即已套用模型朝向/缩放/过热抖动的同一姿态栈内）
 * 用同一 {@code furnaceModel} 补画一帧冰蓝火焰贴图（{@code LightTexture.FULL_BRIGHT}，与 ES 点燃层同参数）。
 *
 * <p>{@code popPose()} 在 {@code render} 里只出现一次且在 {@code X_OFFSET==0 && Y_OFFSET==0 && Z_OFFSET==1}
 * 分支末尾，故 {@code shift = BEFORE} 只会落在主部件上，不会画到 3×3 多部件结构的外围。</p>
 */
@Mixin(value = AlloyFurnaceRenderer.class, remap = false)
public abstract class AlloyFurnaceRendererMixin {

    @Shadow
    @Final
    private AlloyFurnaceRenderer.AlloyFurnaceModel furnaceModel;

    @Inject(method = "render(Lcn/leolezury/eternalstarlight/common/block/entity/AlloyFurnaceBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V",
                    shift = At.Shift.BEFORE),
            remap = false, require = 1, allow = 1)
    private void dimblend$renderCoolingBlueFlame(AlloyFurnaceBlockEntity blockEntity, float partialTicks,
            PoseStack stack, MultiBufferSource bufferSource, int light, int overlay, CallbackInfo ci) {
        if (blockEntity instanceof AlloyFurnaceAutoAccess auto
                && auto.dimblend$isAutoMode() && auto.dimblend$isStopped() && !blockEntity.isLit()) {
            this.furnaceModel.renderToBuffer(stack,
                    bufferSource.getBuffer(RenderType.entityCutoutNoCull(
                            AlloyFurnaceAutoClientVisuals.blueLitTexture(blockEntity.clientAnimationTicks))),
                    LightTexture.FULL_BRIGHT, overlay);
        }
    }
}