package dimblend.experience.mixin.advancement.client;

import dimblend.experience.client.advancement.GuideAdvancementFocusMath;
import dimblend.experience.client.advancement.GuideAdvancementFocusState;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 未读卡片导览的高亮：自动巡览当前卡的明亮金框 + 播完后「等待悬停确认」的醒目高亮环。
 *
 * <p><b>绘制（{@code draw} RETURN）</b>：此时 pose 已平移到内容视口并叠加了 scroll，scissor 仍是 234x113
 * 视口，坐标与 widget 自身 26x26 图标框同一坐标系：</p>
 * <ul>
 *   <li>{@code tourActive && isCurrent(id)}：明亮脉冲金框（2px 金色边框 + 四角 2px 亮金角标，
 *       alpha {@link GuideAdvancementFocusMath#currentHighlightAlpha(long)} 150..255）；</li>
 *   <li>否则 {@code isAwaitingHover(id)}：清晰醒目的脉冲高亮环（整圈高亮金环 + 四角 3px 粗亮角标，
 *       alpha {@link GuideAdvancementFocusMath#awaitingHighlightAlpha(long)} 170..255）——本批播过的卡片在
 *       播放结束后仍保持高亮（跨页签、跨界面关闭），直到鼠标悬停确认或登出。</li>
 * </ul>
 *
 * <p><b>悬停确认（{@code drawHover} HEAD）</b>：原版 {@code AdvancementTab.drawTooltips} 只在鼠标真正落在
 * 该 widget 上（{@code isMouseOver} 为真）时才调用 {@code drawHover}。这里把「本帧悬停到该卡」交给
 * {@link GuideAdvancementFocusState#onHover(ResourceLocation)} 状态机：先记入本帧 hoveredThisFrame；
 * 自动巡览进行中不确认；程序主动定位聚焦帧（单卡打开自动居中 / 巡览切卡、播完或停止）或指针自定位帧起
 * 一直没离开该卡（{@code suppressedUntilLeave}）时也不确认——必须等指针离开该卡后再次移入，才按真实悬停
 * 确认清除该卡高亮（{@link GuideAdvancementFocusState#endRenderFrame()} 负责结算离场）。</p>
 */
@Mixin(AdvancementWidget.class)
public abstract class AdvancementWidgetFocusMixin {
    private static final int BOX_OFFSET_X = 3;
    private static final int BOX_WIDTH = 26;
    private static final int BOX_HEIGHT = 26;
    private static final int CURRENT_INSET = 2;
    private static final int CURRENT_THICKNESS = 2;
    private static final int AWAITING_INSET = 1;
    private static final int AWAITING_BRACKET_OUTSET = 1;
    private static final int BRACKET_LENGTH = 7;

    @Shadow
    @Final
    private AdvancementNode advancementNode;

    @Shadow
    @Final
    private DisplayInfo display;

    @Shadow
    @Nullable
    private AdvancementProgress progress;

    @Shadow
    @Final
    private int x;

    @Shadow
    @Final
    private int y;

    @Inject(
            method = "draw(Lnet/minecraft/client/gui/GuiGraphics;II)V",
            at = @At("RETURN"),
            require = 1,
            allow = 1
    )
    private void dimblend$drawFocusHighlight(GuiGraphics graphics, int originX, int originY, CallbackInfo ci) {
        if (this.display.isHidden() && (this.progress == null || !this.progress.isDone())) {
            // 与原版 draw 的可见条件一致：隐藏且未完成的 widget 不画图标，也不该画高亮框。
            return;
        }
        ResourceLocation cardId = this.advancementNode.holder().id();
        boolean tourCard = GuideAdvancementFocusState.isTourActive()
                && GuideAdvancementFocusState.isCurrent(cardId);
        boolean awaiting = GuideAdvancementFocusState.isAwaitingHover(cardId);
        if (!tourCard && !awaiting) {
            return;
        }
        int left = originX + this.x + BOX_OFFSET_X;
        int top = originY + this.y;
        long now = Util.getMillis();
        if (tourCard) {
            dimblend$drawCurrentFrame(graphics, left, top, GuideAdvancementFocusMath.currentHighlightAlpha(now));
        } else {
            dimblend$drawAwaitingFrame(graphics, left, top, GuideAdvancementFocusMath.awaitingHighlightAlpha(now));
        }
    }

    /**
     * 悬停上报（“看过了”的悬停确认）：交给 {@link GuideAdvancementFocusState#onHover(ResourceLocation)}
     * 记录本帧悬停并走静止指针守卫（自动巡览中 / 程序定位首帧 / 未离开前均不清除高亮）。
     */
    @Inject(
            method = "drawHover(Lnet/minecraft/client/gui/GuiGraphics;IIFII)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$acknowledgeHover(GuiGraphics graphics, int originX, int originY, float fade,
                                           int mouseX, int mouseY, CallbackInfo ci) {
        GuideAdvancementFocusState.onHover(this.advancementNode.holder().id());
    }

    /** 自动巡览当前卡：明亮脉冲金框——2px 金色边框 + 四角 2px 亮金角标（0xF6D77A）。 */
    private static void dimblend$drawCurrentFrame(GuiGraphics graphics, int left, int top, int alpha) {
        int outerLeft = left - CURRENT_INSET;
        int outerTop = top - CURRENT_INSET;
        int outerRight = left + BOX_WIDTH + CURRENT_INSET;
        int outerBottom = top + BOX_HEIGHT + CURRENT_INSET;
        int frame = GuideAdvancementFocusMath.withAlpha(GuideAdvancementFocusMath.GOLD_RGB, alpha);
        // 2px 整圈金框。
        graphics.fill(outerLeft, outerTop, outerRight, outerTop + CURRENT_THICKNESS, frame);
        graphics.fill(outerLeft, outerBottom - CURRENT_THICKNESS, outerRight, outerBottom, frame);
        graphics.fill(outerLeft, outerTop, outerLeft + CURRENT_THICKNESS, outerBottom, frame);
        graphics.fill(outerRight - CURRENT_THICKNESS, outerTop, outerRight, outerBottom, frame);

        // 四角 2px 粗角标：向外多探 1px，压在整圈金框的角上。
        int corner = GuideAdvancementFocusMath.withAlpha(GuideAdvancementFocusMath.GOLD_HIGH_RGB, alpha);
        int bracketLeft = outerLeft - 1;
        int bracketTop = outerTop - 1;
        int bracketRight = outerRight + 1;
        int bracketBottom = outerBottom + 1;
        dimblend$drawCorner(graphics, bracketLeft, bracketTop, 1, 1, BRACKET_LENGTH, 2, corner);
        dimblend$drawCorner(graphics, bracketRight - 1, bracketTop, -1, 1, BRACKET_LENGTH, 2, corner);
        dimblend$drawCorner(graphics, bracketLeft, bracketBottom - 1, 1, -1, BRACKET_LENGTH, 2, corner);
        dimblend$drawCorner(graphics, bracketRight - 1, bracketBottom - 1, -1, -1, BRACKET_LENGTH, 2, corner);
    }

    /**
     * 等待悬停确认（播过的卡片）：清晰醒目的脉冲高亮环——整圈亮金环 + 四角 3px 粗亮角标（0xFFE9A8，
     * 向外探出 1px）。即使只有 1 张未读卡（不进入自动巡览）也会画这一圈，直到鼠标悬停确认。
     */
    private static void dimblend$drawAwaitingFrame(GuiGraphics graphics, int left, int top, int alpha) {
        int outerLeft = left - AWAITING_INSET;
        int outerTop = top - AWAITING_INSET;
        int outerRight = left + BOX_WIDTH + AWAITING_INSET;
        int outerBottom = top + BOX_HEIGHT + AWAITING_INSET;
        int ring = GuideAdvancementFocusMath.withAlpha(GuideAdvancementFocusMath.GOLD_HIGH_RGB, alpha);
        // 1px 整圈高亮环。
        graphics.fill(outerLeft, outerTop, outerRight, outerTop + 1, ring);
        graphics.fill(outerLeft, outerBottom - 1, outerRight, outerBottom, ring);
        graphics.fill(outerLeft, outerTop, outerLeft + 1, outerBottom, ring);
        graphics.fill(outerRight - 1, outerTop, outerRight, outerBottom, ring);

        // 四角 3px 粗亮角标：比巡览中的角标更粗、更亮，明确表示“还没看，悬停确认”。
        int marker = GuideAdvancementFocusMath.withAlpha(GuideAdvancementFocusMath.AWAITING_MARKER_RGB, alpha);
        int bracketLeft = outerLeft - AWAITING_BRACKET_OUTSET;
        int bracketTop = outerTop - AWAITING_BRACKET_OUTSET;
        int bracketRight = outerRight + AWAITING_BRACKET_OUTSET;
        int bracketBottom = outerBottom + AWAITING_BRACKET_OUTSET;
        int length = BRACKET_LENGTH + AWAITING_BRACKET_OUTSET;
        dimblend$drawCorner(graphics, bracketLeft, bracketTop, 1, 1, length, 3, marker);
        dimblend$drawCorner(graphics, bracketRight - 1, bracketTop, -1, 1, length, 3, marker);
        dimblend$drawCorner(graphics, bracketLeft, bracketBottom - 1, 1, -1, length, 3, marker);
        dimblend$drawCorner(graphics, bracketRight - 1, bracketBottom - 1, -1, -1, length, 3, marker);
    }

    /**
     * 画一个 {@code thick}px 粗的 L 形角标。{@code (cornerX, cornerY)} 是角标外沿顶点，
     * {@code dirX/dirY} 指向卡片内部（+1 / -1）。
     */
    private static void dimblend$drawCorner(GuiGraphics graphics, int cornerX, int cornerY, int dirX, int dirY,
                                            int length, int thick, int color) {
        int x0 = dirX > 0 ? cornerX : cornerX - length + 1;
        int x1 = x0 + length;
        int y0 = dirY > 0 ? cornerY : cornerY - length + 1;
        int y1 = y0 + length;
        // 水平臂
        int armTop = dirY > 0 ? y0 : y1 - thick;
        graphics.fill(x0, armTop, x1, armTop + thick, color);
        // 垂直臂
        int armLeft = dirX > 0 ? x0 : x1 - thick;
        graphics.fill(armLeft, y0, armLeft + thick, y1, color);
    }
}