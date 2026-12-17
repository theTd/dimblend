package dimblend.experience.mixin.compat.jei;

import dimblend.experience.compat.jei.JeiWaterPurityRules;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * JEI 流体槽（{@code mezz.jei.library.render.FluidTankRenderer}）的水纯度增强。
 *
 * <ul>
 *   <li><b>tooltip</b>：{@code minecraft:water} 且 {@code minecraft:custom_data} 显式带
 *       {@code Purity}（0..3）时，在 {@code getTooltip} 末尾追加一行
 *       「水质：生水」/「Water Purity: Raw」，纯名用 YAT 水瓶同款颜色；无标签的水完全不动。</li>
 *   <li><b>角标</b>：同一条件下在 16×16 槽右下角画半透明深色药丸 + 纯度单字（肮/生/泉/纯），
 *       文字颜色同样是 YAT 的精确纯度色；纯色底以阴影保证可读性。</li>
 * </ul>
 *
 * <p>JEI 的 {@code setFluidRenderer(...)}（Create 的盆 / 混合 / 灌装等流体槽）与
 * {@code VanillaPlugin} 的默认 FLUID_STACK 渲染器都用这个类，所以一处注入覆盖所有流体槽。
 * 目标类在 JEI 编译期 API 之外，故用 {@code targets} 字符串 + {@code @Pseudo}，由
 * {@code DimBlendMixinPlugin} 按 jei 已加载门控。</p>
 *
 * <p>槽位坐标语义：{@code render(GuiGraphics, T, posX, posY)} 的 {@code posX/posY} 是当前
 * pose 坐标系下槽位左上角（和 {@code FluidTankRenderer} 自己画流体的基准一致）。</p>
 */
@Pseudo
@Mixin(targets = "mezz.jei.library.render.FluidTankRenderer", remap = false)
public abstract class FluidTankRendererWaterPurityMixin {

    @Inject(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;Ljava/lang/Object;II)V",
            at = @At("TAIL"),
            remap = false, require = 1, allow = 1)
    private void dimblend$renderWaterPurityBadge(
            GuiGraphics guiGraphics, Object ingredient, int posX, int posY, CallbackInfo ci) {
        if (!(ingredient instanceof FluidStack stack)) {
            return;
        }
        int purity = JeiWaterPurityRules.purityOf(stack);
        if (purity == JeiWaterPurityRules.PURITY_NONE) {
            return;
        }
        this.dimblend$drawPurityBadge(guiGraphics, posX, posY, purity);
    }

    @Inject(
            method = "getTooltip(Ljava/lang/Object;Lnet/minecraft/world/item/TooltipFlag;)Ljava/util/List;",
            at = @At("RETURN"),
            cancellable = true, remap = false, require = 2, allow = 2)
    private void dimblend$appendWaterPurityTooltip(
            Object ingredient, TooltipFlag tooltipFlag, CallbackInfoReturnable<List<Component>> cir) {
        if (!(ingredient instanceof FluidStack stack)) {
            return;
        }
        int purity = JeiWaterPurityRules.purityOf(stack);
        if (purity == JeiWaterPurityRules.PURITY_NONE) {
            return;
        }
        List<Component> original = cir.getReturnValue();
        List<Component> tooltip = original == null ? new ArrayList<>() : new ArrayList<>(original);
        tooltip.add(JeiWaterPurityRules.tooltipLine(purity));
        cir.setReturnValue(tooltip);
    }

    @Unique
    private void dimblend$drawPurityBadge(GuiGraphics guiGraphics, int posX, int posY, int purity) {
        Component label = JeiWaterPurityRules.badgeLabel(purity);
        Font font = Minecraft.getInstance().font;
        int textWidth = font.width(label);
        if (textWidth <= 0) {
            return;
        }
        // 以 0.5x 字体缩放绘制：坐标按 2 倍虚拟单位计算，32 虚拟单位 = 16 物理像素槽位。
        final float scale = 0.5f;
        int slotVirtual = JeiWaterPurityRules.FLUID_SLOT_SIZE * 2;
        int pillWidth = textWidth + 2;
        int pillHeight = font.lineHeight + 2;
        int x0 = slotVirtual - pillWidth - 1;
        int y0 = slotVirtual - pillHeight - 1;
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) posX, (float) posY, 0.0f);
        guiGraphics.pose().scale(scale, scale, 1.0f);
        guiGraphics.fill(x0, y0, x0 + pillWidth, y0 + pillHeight, 0xC0101010);
        guiGraphics.drawString(font, label, x0 + 1, y0 + 1, JeiWaterPurityRules.badgeTextColor(purity), true);
        guiGraphics.pose().popPose();
    }
}