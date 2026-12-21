package dimblend.experience.mixin.client;

import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.client.advancement.AdvancementPageLayout;
import dimblend.experience.client.advancement.GuideAdvancementFocusMath;
import dimblend.experience.client.advancement.GuideAdvancementFocusState;
import dimblend.experience.client.advancement.GuideAdvancementFocusTracker;
import dimblend.experience.client.advancement.GuideFocusableTab;
import dimblend.experience.client.advancement.GuideUnreadClient;
import dimblend.experience.client.advancement.GuideUnreadOpenGate;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 成就界面「未读卡片导览」：自动跳转到最新未读卡片所在页签并居中、每 2.5 秒自动巡览下一张。
 *
 * <p>会话状态来自 {@link GuideAdvancementFocusState}：{@code GuideUnreadClient} 在
 * {@code ScreenEvent.Opening} 只登记 {@link GuideUnreadOpenGate#openRequested(Object)}
 * （绑定本次 {@code newScreen} 实例），等本 mixin 的 {@code init()V} RETURN 确认该实例真的被显示出来
 * （{@link GuideUnreadOpenGate#confirmInit(Object)}）后才快照未读、开启导览会话并清空未读——打开被
 * 其它模组取消/替换时未读不会白丢，已打开界面的 resize re-init 也不会误消费陈旧登记。本 mixin 只负责界面侧动作：</p>
 * <ol>
 *   <li><b>首帧前定位 + 迟到重试</b>：{@code init()V} RETURN 武装
 *       {@link GuideAdvancementFocusTracker}；每次 {@code render} HEAD 与 {@code onAddAdvancementTask}
 *       RETURN 都尝试一次定位（{@code AdvancementsScreenDefaultTabMixin} 的默认选页、分页 mixin 的
 *       maxPages 在首帧前已落定）：把 {@code selectedTab} 切到当前卡片所在指南页签、同步
 *       {@code tabPage}，并调用页签的 {@link GuideFocusableTab#dimblend$centerOn} 把卡片居中（同时置
 *       {@code centered = true}，原版首次 {@code drawContents} 不再覆盖滚动量）。页签 / widget 还没到
 *       客户端时保持 pending 持续重试；直到定位成功、用户手动点页签/拖动/滚轮、界面关闭或会话结束才停止。
 *       窗口改尺寸触发 re-init 会重新武装并重新居中。</li>
 *   <li><b>自动定时巡览</b>：{@code render} HEAD 用 {@link Util#getMillis()} 调
 *       {@link GuideAdvancementFocusState#tickTour(long)}；返回新卡片 id 时立即切页签 + 居中 + 定位
 *       （下一张 widget 尚未到达则重新武装待定位重试）。{@code N >= 2} 自动推进中，窗口头部右侧画只读的
 *       「自动巡览 x/N」徽标（不拦截任何点击/按键）；播完最后一张徽标消失。不再有手动上一张/下一张步进条，
 *       也不拦截左右方向键。</li>
 *   <li><b>用户交互立即停</b>：任意鼠标按键（左键 0 / 右键 1 / 中键 2）点界面（{@code mouseClicked}）、
 *       拖动（{@code mouseDragged}）、滚轮（{@code mouseScrolled}）以及指南页签的 {@code scroll} 都会立刻
 *       {@link GuideAdvancementFocusState#stopTour()} 并取消待定位；待确认高亮保留，改由悬停确认。</li>
 *   <li><b>静止指针悬停守卫</b>：{@code render} HEAD 调 {@link GuideAdvancementFocusState#beginRenderFrame()}
 *       开始一帧悬停记录、TAIL 调 {@link GuideAdvancementFocusState#endRenderFrame()} 结算；{@code focusCard}
 *       成功（单卡打开自动居中 / 巡览切卡 / 迟到 widget 重试）时标记程序主动定位帧，配合 widget 的
 *       {@code onHover} 防止居中到静止鼠标下方的卡片被误当真实悬停清除高亮。</li>
 *   <li><b>会话结束</b>：{@code removed()} TAIL 取消待定位、停止自动巡览并调
 *       {@link GuideAdvancementFocusState#endSession()}；未悬停确认的高亮跨界面保留，只有登出才清空。</li>
 * </ol>
 *
 * <p>无未读会话时所有注入都在开头短路，原版行为与 {@code AdvancementsScreenDefaultTabMixin}
 * 的默认选页完全保留。本类所有 {@code @Inject} 均不取消目标方法，因此不需要 {@code cancellable = true}。</p>
 */
@Mixin(AdvancementsScreen.class)
public abstract class AdvancementsScreenFocusMixin extends Screen {

    private static final int COLOR_BADGE_BG = 0xE020160C;
    private static final int COLOR_BADGE_BORDER = 0xFF7A5F2A;
    private static final int COLOR_BADGE_TEXT = 0xFFF6D77A;

    @Shadow
    @Final
    private ClientAdvancements advancements;

    @Shadow
    @Final
    private Map<AdvancementHolder, AdvancementTab> tabs;

    @Shadow
    @Nullable
    private AdvancementTab selectedTab;

    @Shadow
    private static int tabPage;

    @Unique
    private final GuideAdvancementFocusTracker dimblend$focusTracker = new GuideAdvancementFocusTracker();

    protected AdvancementsScreenFocusMixin(Component title) {
        super(title);
    }

    @Inject(method = "init()V", at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$armFocus(CallbackInfo ci) {
        // init() 真的跑起来了 = ScreenEvent.Opening 没被取消、newScreen 也没被换成别的界面。
        // 只有本次打开的第一次 init 才结算未读快照 + 清空（窗口改尺寸再次 init 不重复清空/重启会话）。
        if (GuideUnreadOpenGate.confirmInit(this)) {
            GuideUnreadClient.onAdvancementsScreenInit();
        }
        // init() 可能因窗口改尺寸再次触发（页签表重建、scroll 复位）：重新允许定位当前卡片。
        this.dimblend$focusTracker.arm();
    }

    @Inject(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$tickTourBeforeFrame(GuiGraphics graphics, int mouseX, int mouseY,
                                              float partialTick, CallbackInfo ci) {
        // 开始一帧：清空本帧悬停记录；帧间树更新触发的定位标记保留到本帧 TAIL 结算。
        GuideAdvancementFocusState.beginRenderFrame();
        ResourceLocation advanced = GuideAdvancementFocusState.tickTour(Util.getMillis());
        if (advanced != null) {
            // 自动巡览推进到下一张（2.5 秒一张）：立刻切页签、同步 tabPage 并居中。
            if (this.dimblend$focusCard(advanced)) {
                this.dimblend$focusTracker.cancel();
            } else {
                // 下一张卡片的页签/widget 还没到客户端：重新武装待定位，render HEAD / onAddAdvancementTask TAIL
                // 会在 widget 到达后自动重试（选中页签 + 居中）。
                this.dimblend$focusTracker.arm();
            }
        }
        this.dimblend$retryPendingFocus();
    }

    /**
     * 结束一帧悬停结算（render TAIL）：清除一次性定位捕获标记，并移除本帧已离开的 suppressed 卡片
     * （指针离开后再移入即可正常悬停确认）。
     */
    @Inject(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$endRenderFrame(GuiGraphics graphics, int mouseX, int mouseY,
                                         float partialTick, CallbackInfo ci) {
        GuideAdvancementFocusState.endRenderFrame();
    }

    @Inject(method = "onAddAdvancementTask(Lnet/minecraft/advancements/AdvancementNode;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$retryFocusOnTreeUpdate(AdvancementNode node, CallbackInfo ci) {
        // 迟到的成就节点到达并挂上 widget：立刻尝试定位，不必等下一帧。
        this.dimblend$retryPendingFocus();
    }

    /** 待定位重试：widget/页签还没到客户端时保持 pending，下帧 / 下次树更新再试，直到成功或被取消。 */
    @Unique
    private void dimblend$retryPendingFocus() {
        if (!this.dimblend$focusTracker.isPending()) {
            return;
        }
        if (!GuideAdvancementFocusState.isActive()) {
            // 会话已结束（登出 / removed）：不再定位。
            this.dimblend$focusTracker.cancel();
            return;
        }
        boolean focused = this.dimblend$focusCard(GuideAdvancementFocusState.current());
        this.dimblend$focusTracker.tryStep(focused);
    }

    @Inject(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$renderTourBadge(GuiGraphics graphics, int mouseX, int mouseY,
                                          float partialTick, CallbackInfo ci) {
        if (!GuideAdvancementFocusState.showTourBadge()) {
            return;
        }
        int guiLeft = (this.width - GuideAdvancementFocusMath.WINDOW_WIDTH) / 2;
        int guiTop = (this.height - GuideAdvancementFocusMath.WINDOW_HEIGHT) / 2;
        Component label = Component.translatable("hud.dimblend_experience.advancement_tour.auto",
                GuideAdvancementFocusState.position(), GuideAdvancementFocusState.count());
        GuideAdvancementFocusMath.BadgeLayout layout =
                GuideAdvancementFocusMath.tourBadgeLayout(guiLeft, guiTop, this.font.width(label));
        // 抬到窗口/悬浮框之上（与原版 tooltip 的 400 同一套 z 偏置手法，取其下 200 足够越过窗口贴图）。
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 200.0F);
        try {
            int left = layout.x();
            int top = layout.y();
            int right = layout.x() + layout.width();
            int bottom = layout.y() + layout.height();
            // 暖黑底 + 1px 暗金边框（只读徽标，不响应鼠标）。
            graphics.fill(left, top, right, bottom, COLOR_BADGE_BG);
            graphics.fill(left, top, right, top + 1, COLOR_BADGE_BORDER);
            graphics.fill(left, bottom - 1, right, bottom, COLOR_BADGE_BORDER);
            graphics.fill(left, top, left + 1, bottom, COLOR_BADGE_BORDER);
            graphics.fill(right - 1, top, right, bottom, COLOR_BADGE_BORDER);
            graphics.drawString(this.font, label, left + GuideAdvancementFocusMath.TOUR_BADGE_PADDING_X,
                    top + (layout.height() - 8) / 2, COLOR_BADGE_TEXT, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * 玩家在成就界面按下任意鼠标按键（左键 0 / 右键 1 / 中键 2）：自动巡览立即停止并放弃待定位
     * （停掉巡览不清除待确认高亮；停巡览按程序主动定位处理，避免静止指针同帧误清）。
     * 非巡览期间手动点页签也放弃待定位，避免稍后树更新/widget 到达时把用户从自己选的页签拽走。
     */
    @Inject(
            method = "mouseClicked(DDI)Z",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$stopTourOnClick(double mouseX, double mouseY, int button,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (GuideAdvancementFocusState.stopTourOnMouseClick(button)) {
            this.dimblend$focusTracker.cancel();
            return;
        }
        // 用户手动点了某个页签：放弃待定位重试，避免稍后树更新/widget 到达时把用户从自己选的页签拽走。
        if (this.dimblend$focusTracker.isPending() && this.dimblend$tabAt(mouseX, mouseY) != null) {
            this.dimblend$focusTracker.cancel();
        }
    }

    /** 玩家按住鼠标拖动内容视口：自动巡览立即停止并放弃待定位。 */
    @Inject(
            method = "mouseDragged(DDIDD)Z",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$stopTourOnDrag(double mouseX, double mouseY, int button,
                                         double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        this.dimblend$userInterruptedTour();
    }

    /** 玩家滚动滚轮：自动巡览立即停止并放弃待定位。 */
    @Inject(
            method = "mouseScrolled(DDDD)Z",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$stopTourOnScroll(double mouseX, double mouseY, double scrollX, double scrollY,
                                           CallbackInfoReturnable<Boolean> cir) {
        this.dimblend$userInterruptedTour();
    }

    @Unique
    private void dimblend$userInterruptedTour() {
        if (GuideAdvancementFocusState.isTourActive()) {
            GuideAdvancementFocusState.stopTour();
            this.dimblend$focusTracker.cancel();
        }
    }

    /** 与 {@code AdvancementsScreen.mouseClicked} 相同的页签命中判断（窗口左上角 (width-252)/2, (height-140)/2）。 */
    @Nullable
    @Unique
    private AdvancementTab dimblend$tabAt(double mouseX, double mouseY) {
        int guiLeft = (this.width - GuideAdvancementFocusMath.WINDOW_WIDTH) / 2;
        int guiTop = (this.height - GuideAdvancementFocusMath.WINDOW_HEIGHT) / 2;
        for (AdvancementTab tab : this.tabs.values()) {
            if (tab.isMouseOver(guiLeft, guiTop, mouseX, mouseY)) {
                return tab;
            }
        }
        return null;
    }

    @Inject(method = "removed()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$endFocusSession(CallbackInfo ci) {
        // 关闭界面：取消待定位 + 停止自动巡览 + 结束会话；unseenHighlights 保留（未悬停确认的卡片重开仍高亮）。
        this.dimblend$focusTracker.cancel();
        GuideAdvancementFocusState.stopTour();
        GuideAdvancementFocusState.endSession();
    }

    /**
     * 切到卡片所在的指南页签（同步 tabPage）并把卡片居中。卡片不在客户端成就树/页签里时
     * 返回 false（不抛异常，界面停在原状态）。
     */
    @Unique
    private boolean dimblend$focusCard(@Nullable ResourceLocation cardId) {
        if (cardId == null) {
            return false;
        }
        String tabKey = GuideAdvancements.cardTabOf(cardId);
        if (tabKey == null) {
            return false;
        }
        ResourceLocation rootId = GuideAdvancements.id(GuideAdvancements.GUIDE_PREFIX + tabKey + "/root");
        AdvancementHolder rootHolder = null;
        for (AdvancementHolder holder : this.tabs.keySet()) {
            if (rootId.equals(holder.id())) {
                rootHolder = holder;
                break;
            }
        }
        if (rootHolder == null) {
            return false;
        }
        AdvancementTab tab = this.tabs.get(rootHolder);
        if (tab == null) {
            return false;
        }
        AdvancementHolder cardHolder = this.advancements.get(cardId);
        AdvancementWidget widget = cardHolder == null ? null : tab.getWidget(cardHolder);
        if (widget == null) {
            return false;
        }
        AdvancementPageLayout.TabSlot slot = AdvancementPageLayout.preparedSlot(rootId);
        if (slot != null) {
            tabPage = slot.page();
        }
        if (this.selectedTab != tab) {
            this.advancements.setSelectedTab(rootHolder, false);
        }
        if (this.selectedTab != tab) {
            // 兜底：监听器回调缺失时也保证内容视口切到目标页签。
            this.selectedTab = tab;
        }
        if (tab instanceof GuideFocusableTab focusable) {
            focusable.dimblend$centerOn(widget.getX(), widget.getY());
        }
        // 程序主动定位聚焦（单卡打开自动居中 / 巡览切卡 / 迟到 widget 重试成功）：本帧落在该卡上的悬停
        // 视为静止指针误触，加入 suppressedUntilLeave 等指针离开后再次移入才确认。
        GuideAdvancementFocusState.markProgrammaticFocus();
        return true;
    }
}