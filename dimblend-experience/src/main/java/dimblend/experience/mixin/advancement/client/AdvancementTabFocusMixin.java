package dimblend.experience.mixin.advancement.client;

import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.client.advancement.GuideAdvancementFocusMath;
import dimblend.experience.client.advancement.GuideAdvancementFocusState;
import dimblend.experience.client.advancement.GuideFocusableTab;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「未读卡片导览」的页签居中入口（实现 {@link GuideFocusableTab} 鸭子接口）。
 *
 * <p>把 {@code scrollX/scrollY} 设到目标卡片居中位置并置 {@code centered = true}，
 * 使原版 {@code drawContents} 的「首次绘制按外接框中心」分支不再覆盖本次导览的滚动量
 * （居中公式与钳制规则见 {@link GuideAdvancementFocusMath#centeredScroll}）。</p>
 *
 * <p>{@code scroll(DD)} HEAD：指南页签的手动拖动改走聚焦范围
 * （{@link GuideAdvancementFocusMath#scroll}）。原版拖动边界 {@code [-(maxX-234), 0]} 会把
 * 第 0 列居中需要的正滚动量一拖就钳回 0（瞬移），短轴则完全不动；聚焦范围从当前量连续累加，
 * 不会跳变。拖动/滚轮都经过本方法：指南页签一被手动滚动就立即
 * {@link GuideAdvancementFocusState#stopTour()}（停掉自动巡览但保留待确认高亮）。
 * DBL 页签由 {@code AdvancementTabDblMixin} 自己的固定外接框接管，此处不干预。</p>
 */
@Mixin(AdvancementTab.class)
public abstract class AdvancementTabFocusMixin implements GuideFocusableTab {

    @Shadow
    @Final
    private AdvancementNode rootNode;

    @Shadow
    private double scrollX;

    @Shadow
    private double scrollY;

    @Shadow
    private int minX;

    @Shadow
    private int minY;

    @Shadow
    private int maxX;

    @Shadow
    private int maxY;

    @Shadow
    private boolean centered;

    @Override
    public void dimblend$centerOn(int widgetX, int widgetY) {
        GuideAdvancementFocusMath.Scroll scroll = GuideAdvancementFocusMath.centeredScroll(
                widgetX, widgetY, this.minX, this.maxX, this.minY, this.maxY);
        this.scrollX = scroll.x();
        this.scrollY = scroll.y();
        this.centered = true;
    }

    @Inject(method = "scroll(DD)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$scrollFromFocused(double dragX, double dragY, CallbackInfo ci) {
        if (!GuideAdvancements.isGuideRoot(this.rootNode)) {
            return;
        }
        // 玩家手动拖动 / 滚轮：立即停止自动巡览（不清除 unseenHighlights；待确认高亮改用悬停确认）。
        GuideAdvancementFocusState.stopTour();
        GuideAdvancementFocusMath.Scroll next = GuideAdvancementFocusMath.scroll(
                this.scrollX, this.scrollY, dragX, dragY, this.minX, this.maxX, this.minY, this.maxY);
        this.scrollX = next.x();
        this.scrollY = next.y();
        ci.cancel();
    }
}