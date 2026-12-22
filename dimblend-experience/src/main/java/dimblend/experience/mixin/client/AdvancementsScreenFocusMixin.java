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
 * 成就界面「未读指南卡」聚焦与页签未读标记：每次打开（包括未悬停确认直接关闭后重开）都跳转到当前最新
 * 未看卡片所在页签并居中，没有定时自动轮播；第一页所有仍有未读指南卡的页签在右上角显示脉动琥珀金标记。
 *
 * <p>会话状态来自 {@link GuideAdvancementFocusState}：{@code GuideUnreadClient} 在
 * {@code ScreenEvent.Opening} 只登记 {@link GuideUnreadOpenGate#openRequested(Object)}
 * （绑定本次 {@code newScreen} 实例），等本 mixin 的 {@code init()V} RETURN 确认该实例真的被显示出来
 * （{@link GuideUnreadOpenGate#confirmInit(Object)}）后才快照未读、开启会话并收起 HUD——打开被
 * 其它模组取消/替换时不会误消费登记，已打开界面的 resize re-init 也不会误消费陈旧登记。打开界面不再清空
 * 服务端未读：未读卡只在玩家真正悬停确认某张卡时按单卡 ack 移除，重连后由服务端权威同步重新水合
 * （{@link GuideAdvancementFocusState#syncFromServer}），界面开着时新解锁的卡由
 * {@link GuideAdvancementFocusState#mergeUnlocked} 立即并入高亮与页签标记。本 mixin 只负责界面侧动作：</p>
 * <ol>
 *   <li><b>首帧前定位 + 迟到重试（每次打开都跳最新未看）</b>：{@code init()V} RETURN 武装
 *       {@link GuideAdvancementFocusTracker}；每次 {@code render} HEAD 与 {@code onAddAdvancementTask}
 *       RETURN 都尝试一次定位（{@code AdvancementsScreenDefaultTabMixin} 的默认选页、分页 mixin 的
 *       maxPages 在首帧前已落定）：把 {@code selectedTab} 切到 {@link GuideAdvancementFocusState#current()}
 *       （{@code unseenHighlights} 中排在最前面的最新未看卡）所在指南页签、同步 {@code tabPage}，并调用页签的
 *       {@link GuideFocusableTab#dimblend$centerOn} 把卡片居中（同时置 {@code centered = true}，原版首次
 *       {@code drawContents} 不再覆盖滚动量）。页签 / widget 还没到客户端时保持 pending 持续重试；直到定位
 *       成功、用户手动点页签、界面关闭或会话结束才停止。窗口改尺寸触发 re-init 会重新武装并重新居中。</li>
 *   <li><b>页签未读标记</b>：{@code renderWindow(GuiGraphics;II)V} TAIL 遍历当前页（{@code getPage() == tabPage}）
 *       的页签，只处理指南页签（{@code GuideAdvancements.tabOf(tab.getRootNode().holder().id())} 非空）且
 *       {@link GuideAdvancementFocusState#isTabUnread(String)} 为真者，在 ABOVE 槽位页签右上角叠加一个醒目的
 *       脉动琥珀金圆点（1px 深色描边 + 亮金高光，坐标由
 *       {@link GuideAdvancementFocusMath#tabUnreadMarker(int, int, int)} 计算，不遮挡 16×16 物品图标）；
 *       z 抬升 200 保证画在 {@code renderFakeItem}（z≈150）的图标之上。某页签最后一张未读卡被悬停确认后
 *       {@code isTabUnread} 自动变 false，该页签标记随之消失，其它仍有未读卡的页签继续保留。</li>
 *   <li><b>用户点页签放弃待定位</b>：待定位期间玩家手动点到页签（{@code mouseClicked} HEAD，
 *       {@link #dimblend$tabAt} 与原版一致带 {@code getPage() == tabPage} 过滤）即取消待定位，避免稍后
 *       widget 到达时把用户从自己选的页签拽走。</li>
 *   <li><b>静止指针悬停守卫</b>：{@code render} HEAD 调 {@link GuideAdvancementFocusState#beginRenderFrame()}
 *       开始一帧悬停记录、TAIL 调 {@link GuideAdvancementFocusState#endRenderFrame()} 结算；{@code focusCard}
 *       成功（打开自动居中最新卡 / 迟到 widget 重试）时标记程序主动定位帧，配合 widget 的 {@code onHover}
 *       防止居中到视口中心的静止鼠标在首帧误清该卡高亮（必须移出再移入才清除）。</li>
 *   <li><b>会话结束</b>：{@code removed()} TAIL 取消待定位并调
 *       {@link GuideAdvancementFocusState#endSession()}；未悬停确认的高亮与页签标记跨界面保留，只有登出
 *       或服务端权威同步（如成就被撤销）才移除。</li>
 * </ol>
 *
 * <p>无未读会话时所有注入都在开头短路，原版行为与 {@code AdvancementsScreenDefaultTabMixin}
 * 的默认选页完全保留。本类所有 {@code @Inject} 均不取消目标方法，因此不需要 {@code cancellable = true}。</p>
 */
@Mixin(AdvancementsScreen.class)
public abstract class AdvancementsScreenFocusMixin extends Screen {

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
        // 只有本次打开的第一次 init 才结算未读快照 + 开启会话 + 收起 HUD（窗口改尺寸再次 init 不重复结算/重启会话）。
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
    private void dimblend$beginFocusFrame(GuiGraphics graphics, int mouseX, int mouseY,
                                          float partialTick, CallbackInfo ci) {
        // 开始一帧：清空本帧悬停记录；帧间树更新触发的定位标记保留到本帧 TAIL 结算。
        GuideAdvancementFocusState.beginRenderFrame();
        // 只定位 current()（当前最新未看卡）：首帧 / 迟到 widget 到达 / 重开界面时定向选中并居中一次，不再定时轮播。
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

    /**
     * 第一页（page 0）所有仍有未读指南卡的页签：在页签右上角叠加醒目的脉动琥珀金未读标记。
     * 挂到 {@code renderWindow} TAIL：此时窗口贴图、当前页页签与 {@code renderFakeItem} 物品图标都已画完。
     */
    @Inject(
            method = "renderWindow(Lnet/minecraft/client/gui/GuiGraphics;II)V",
            at = @At("TAIL"),
            require = 1,
            allow = 1
    )
    private void dimblend$renderTabUnreadMarkers(GuiGraphics graphics, int offsetX, int offsetY, CallbackInfo ci) {
        long now = Util.getMillis();
        for (AdvancementTab tab : this.tabs.values()) {
            if (tab.getPage() != tabPage) {
                continue;
            }
            String tabKey = GuideAdvancements.tabOf(tab.getRootNode().holder().id());
            if (tabKey == null || !GuideAdvancementFocusState.isTabUnread(tabKey)) {
                continue;
            }
            int index = tab.getIndex();
            if (index < 0 || index >= GuideAdvancementFocusMath.TAB_ABOVE_MAX_SLOTS) {
                // 指南页签恒在 ABOVE 槽位 0..4；其它槽位类型不由本几何处理。
                continue;
            }
            GuideAdvancementFocusMath.TabUnreadMarker marker =
                    GuideAdvancementFocusMath.tabUnreadMarker(offsetX, offsetY, index);
            this.dimblend$drawTabUnreadMarker(graphics, marker, now);
        }
    }

    /**
     * 画页签右上角的未读圆点：7×7 圆形像素点（逐行收边成圆），1px 深色描边，内部琥珀金随 1.2 秒脉冲呼吸，
     * 左上 2×2 亮金高光。z 抬升 200，确保画在 {@code renderFakeItem} 物品图标（z≈150）之上。
     */
    @Unique
    private void dimblend$drawTabUnreadMarker(GuiGraphics graphics,
                                              GuideAdvancementFocusMath.TabUnreadMarker marker, long now) {
        int alpha = GuideAdvancementFocusMath.awaitingHighlightAlpha(now);
        int border = GuideAdvancementFocusMath.withAlpha(GuideAdvancementFocusMath.TAB_UNREAD_MARKER_BORDER_RGB, 255);
        int fill = GuideAdvancementFocusMath.withAlpha(GuideAdvancementFocusMath.TAB_UNREAD_MARKER_FILL_RGB, alpha);
        int highlight = GuideAdvancementFocusMath.withAlpha(
                GuideAdvancementFocusMath.TAB_UNREAD_MARKER_HIGHLIGHT_RGB, alpha);
        int size = marker.size();
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 200.0F);
        try {
            // 1px 深色描边的圆形外轮廓：按行内缩收边（7×7 → 行宽 3/5/7/7/7/5/3）。
            for (int row = 0; row < size; row++) {
                int edge = Math.min(row, size - 1 - row);
                int inset = Math.max(0, 2 - edge);
                graphics.fill(marker.x() + inset, marker.y() + row,
                        marker.x() + size - inset, marker.y() + row + 1, border);
            }
            // 内部琥珀金填充（再内缩 1px，露出 1px 描边）。
            for (int row = 1; row < size - 1; row++) {
                int edge = Math.min(row, size - 1 - row);
                int inset = Math.max(0, 2 - edge) + 1;
                graphics.fill(marker.x() + inset, marker.y() + row,
                        marker.x() + size - inset, marker.y() + row + 1, fill);
            }
            // 左上 2×2 亮金高光。
            graphics.fill(marker.x() + 2, marker.y() + 2, marker.x() + 4, marker.y() + 4, highlight);
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * 待定位期间玩家手动点到某个当前页签：放弃待定位重试，避免稍后树更新/widget 到达时把用户从自己选的
     * 页签拽走。停掉待定位不清除任何待确认高亮（改由悬停确认）。
     */
    @Inject(
            method = "mouseClicked(DDI)Z",
            at = @At("HEAD"),
            require = 1,
            allow = 1
    )
    private void dimblend$cancelPendingFocusOnTabClick(double mouseX, double mouseY, int button,
                                                       CallbackInfoReturnable<Boolean> cir) {
        if (this.dimblend$focusTracker.isPending() && this.dimblend$tabAt(mouseX, mouseY) != null) {
            this.dimblend$focusTracker.cancel();
        }
    }

    /**
     * 与 {@code AdvancementsScreen.mouseClicked} 相同的页签命中判断（窗口左上角 (width-252)/2, (height-140)/2）：
     * 只匹配当前页（{@code getPage() == tabPage}）的页签，与原版一致。
     */
    @Nullable
    @Unique
    private AdvancementTab dimblend$tabAt(double mouseX, double mouseY) {
        int guiLeft = (this.width - GuideAdvancementFocusMath.WINDOW_WIDTH) / 2;
        int guiTop = (this.height - GuideAdvancementFocusMath.WINDOW_HEIGHT) / 2;
        for (AdvancementTab tab : this.tabs.values()) {
            if (tab.getPage() == tabPage && tab.isMouseOver(guiLeft, guiTop, mouseX, mouseY)) {
                return tab;
            }
        }
        return null;
    }

    @Inject(method = "removed()V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$endFocusSession(CallbackInfo ci) {
        // 关闭界面：取消待定位 + 结束会话；unseenHighlights 保留（未悬停确认的卡片高亮与页签标记重开仍在）。
        this.dimblend$focusTracker.cancel();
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
        // 程序主动定位聚焦（打开自动居中最新解锁卡 / 迟到 widget 重试成功）：本帧落在该卡上的悬停
        // 视为静止指针误触，加入 suppressedUntilLeave 等指针离开后再次移入才确认。
        GuideAdvancementFocusState.markProgrammaticFocus();
        return true;
    }
}