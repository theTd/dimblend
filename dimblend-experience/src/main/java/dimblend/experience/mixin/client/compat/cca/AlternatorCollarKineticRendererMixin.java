package dimblend.experience.mixin.client.compat.cca;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import dimblend.experience.client.compat.cca.AlternatorCollarRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 交流发电机贴装于物理转向架时的 8×8×1 黄铜套环渲染混入（2026-12-29，修复 B5）。
 *
 * <p>先前通过 {@code EntityRenderersEvent.RegisterRenderers} 覆盖 {@code ALTERNATOR} 的渲染器，
 * 会与 {@code createaddition} Registrate 的同优先级注册发生顺序竞态而被盖回原版
 * {@code AlternatorRenderer}。直接混入 {@link KineticBlockEntityRenderer#renderSafe} 的全部
 * {@code RETURN} 点（Flywheel 启用早退与非 Flywheel 完整渲染两条返回路径），彻底消除注册竞态，
 * 并在普通世界、Sable 子层级与 Ponder 场景均稳定绘制一次。</p>
 */
@Mixin(KineticBlockEntityRenderer.class)
public abstract class AlternatorCollarKineticRendererMixin {

    @Inject(method = "renderSafe", at = @At("RETURN"), require = 1, allow = 2)
    private void dimblend$renderAlternatorBrassCollar(KineticBlockEntity be, float partialTicks, PoseStack ms,
            MultiBufferSource buffer, int light, int overlay, CallbackInfo ci) {
        if (be instanceof AlternatorBlockEntity alternator) {
            AlternatorCollarRenderer.renderCollarIfMounted(alternator, ms, buffer, light, overlay);
        }
    }
}
