package dimblend.experience.mixin.advancement.client;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import java.util.List;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 散点布局没有「父在上、子在下一行」的语义，原版的折线连接会变成一团乱麻，
 * 所以 DBL tab 内直接不画连接线（原版成就树不受影响）。
 *
 * <p>root 是散点环的圆心、不是真实节点：即使管理员用 {@code /advancement grant} 把 root
 * 标记完成，也不画它的图标/悬停框——{@code draw} 在 HEAD 处对 root 只递归画 children
 * （36 个子节点的落点不变），{@code isMouseOver} 对 root 恒 false，避免 (0,0) 处出现
 * 幽灵 tooltip。</p>
 */
@Mixin(AdvancementWidget.class)
public abstract class AdvancementWidgetDblMixin {

    @Shadow
    @Final
    private AdvancementNode advancementNode;

    @Shadow
    @Final
    private List<AdvancementWidget> children;

    @Inject(
            method = "drawConnectivity(Lnet/minecraft/client/gui/GuiGraphics;IIZ)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$hideConnectivity(GuiGraphics graphics, int x, int y, boolean shadow, CallbackInfo ci) {
        if (GuideAdvancements.isCustomTab(this.advancementNode)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "draw(Lnet/minecraft/client/gui/GuiGraphics;II)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$hideRootIcon(GuiGraphics graphics, int x, int y, CallbackInfo ci) {
        if (DblAdvancements.isRoot(this.advancementNode) || GuideAdvancements.isGuideRoot(this.advancementNode)) {
            for (AdvancementWidget child : this.children) {
                child.draw(graphics, x, y);
            }
            ci.cancel();
        }
    }

    @Inject(
            method = "isMouseOver(IIII)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$hideRootHover(int mouseX, int mouseY, int x, int y, CallbackInfoReturnable<Boolean> cir) {
        if (DblAdvancements.isRoot(this.advancementNode) || GuideAdvancements.isGuideRoot(this.advancementNode)) {
            cir.setReturnValue(false);
        }
    }
}
