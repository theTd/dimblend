package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 未读卡片导览（自动定时巡览 + 悬停确认高亮）的静态契约：
 * <ol>
 *   <li>三支客户端 mixin 只注册在 {@code dimblend_experience.mixins.json} 的 {@code client} 段，
 *       绝不能进 common {@code mixins} 段（专用服务端安全）。</li>
 *   <li>{@code GuideUnreadClient.onAdvancementsScreenInit} 必须在 {@code onAdvancementsOpened()} 清空未读
 *       之前用 {@code unreadNewestFirst()} + {@code Util.getMillis()} 开启自动巡览会话；登出调用
 *       {@code onLogout()}（清空待确认高亮 + 结束会话），界面关闭只调 {@code endSession()}。</li>
 *   <li>界面 mixin：不取消任何目标方法（无 {@code cancellable = true} / {@code setReturnValue} /
 *       {@code ci.cancel()}），不再拦截左右方向键、不再有步进条；每帧用 {@code tickTour(Util.getMillis())}
 *       自动推进；{@code mouseClicked / mouseDragged / mouseScrolled} 立即 {@code stopTour()}；
 *       {@code removed()} 清理会话；只读徽标用新文案键。</li>
 *   <li>widget mixin：{@code draw} RETURN 区分「巡览当前卡亮金框」与「等待悬停确认高亮环」；
 *       {@code drawHover} HEAD 仅在 {@code !isTourActive()} 时悬停确认。</li>
 *   <li>页签 mixin：拖动/滚轮（{@code scroll}）立即 {@code stopTour()}，居中仍走纯函数。</li>
 *   <li>巡览徽标文案三种语言齐全，旧的上一张/下一张步进条文案已移除。</li>
 * </ol>
 */
class GuideAdvancementFocusContractTest {
    private static final String SCREEN_MIXIN =
            "src/main/java/dimblend/experience/mixin/client/AdvancementsScreenFocusMixin.java";
    private static final String WIDGET_MIXIN =
            "src/main/java/dimblend/experience/mixin/advancement/client/AdvancementWidgetFocusMixin.java";
    private static final String TAB_MIXIN =
            "src/main/java/dimblend/experience/mixin/advancement/client/AdvancementTabFocusMixin.java";
    private static final String UNREAD_CLIENT =
            "src/main/java/dimblend/experience/client/advancement/GuideUnreadClient.java";
    private static final String FOCUS_STATE =
            "src/main/java/dimblend/experience/client/advancement/GuideAdvancementFocusState.java";

    @Test
    void newMixinsAreRegisteredOnlyInTheClientSection() throws IOException {
        JsonObject config = JsonParser.parseString(readSource("src/main/resources/dimblend_experience.mixins.json"))
                .getAsJsonObject();
        List<String> common = names(config.getAsJsonArray("mixins"));
        List<String> client = names(config.getAsJsonArray("client"));
        for (String mixin : List.of(
                "client.AdvancementsScreenFocusMixin",
                "advancement.client.AdvancementWidgetFocusMixin",
                "advancement.client.AdvancementTabFocusMixin")) {
            assertTrue(client.contains(mixin), "client 段必须注册 " + mixin);
            assertFalse(common.contains(mixin), "common mixins 段绝不能出现客户端 mixin: " + mixin);
        }
    }

    @Test
    void unreadClientSnapshotsBeforeClearingAndLogsOutByWipingHighlights() throws IOException {
        String source = stripComments(readSource(UNREAD_CLIENT));
        String snapshot = "GuideAdvancementFocusState.beginSession(GuideUnreadHud.unreadNewestFirst(), Util.getMillis())";
        int snapshotIndex = source.indexOf(snapshot);
        int clearIndex = source.indexOf("GuideUnreadHud.onAdvancementsOpened()");
        assertTrue(snapshotIndex >= 0, "onAdvancementsScreenInit 必须用 newest-first 快照 + 起始时刻开启自动巡览会话");
        assertTrue(clearIndex > snapshotIndex, "快照必须先于 onAdvancementsOpened() 清空未读");

        // 生命周期硬化（Blocking #5）：Opening 只登记待确认打开，不快照、不清空。
        int openingIndex = source.indexOf("public static void onScreenOpening(");
        int initPostIndex = source.indexOf("public static void onScreenInitPost(");
        assertTrue(openingIndex >= 0 && initPostIndex > openingIndex, "保留 onScreenOpening / onScreenInitPost");
        String openingBody = source.substring(openingIndex, initPostIndex);
        assertFalse(openingBody.contains("beginSession("), "Opening 里不能开启导览会话（打开可能被取消/替换）");
        assertFalse(openingBody.contains("onAdvancementsOpened()"), "Opening 里不能清空未读（打开可能被取消/替换）");
        assertTrue(openingBody.contains("event.isCanceled()"), "Opening 必须跳过已取消事件");
        assertTrue(openingBody.contains("GuideUnreadOpenGate.openRequested(event.getNewScreen())"),
                "Opening 只登记待确认打开并绑定本次 newScreen 实例");
        assertTrue(source.contains("GuideUnreadOpenGate.openAbandoned()"), "取消/被替换的打开必须撤销登记");
        assertTrue(source.contains("GuideUnreadOpenGate.abandonIfNot(event.getScreen())"),
                "Init.Post 实际界面与登记实例不一致时必须撤销陈旧登记");
        assertTrue(source.contains("ScreenEvent.Init.Post"), "Init.Post 核对实际打开的界面是否为成就界面");
        assertTrue(source.contains("public static void onAdvancementsScreenInit()"),
                "未读结算必须收进 init 确认后才调用的 onAdvancementsScreenInit");
        int logoutIndex = source.indexOf("onLoggingOut");
        assertTrue(logoutIndex >= 0, "必须保留 onLoggingOut");
        String logoutBody = source.substring(logoutIndex);
        assertTrue(logoutBody.contains("GuideUnreadOpenGate.reset()"), "登出必须清空打开闸门");
        assertTrue(logoutBody.contains("GuideAdvancementFocusState.onLogout()"),
                "登出必须调 onLogout()（唯一清空 unseenHighlights 的入口）");
        assertFalse(logoutBody.contains("GuideAdvancementFocusState.endSession()"),
                "登出不能只调 endSession()（那会保留未悬停确认的高亮）");
    }

    @Test
    void screenMixinAutoToursStopsOnInteractionAndNeverCancelsVanilla() throws IOException {
        String source = stripComments(readSource(SCREEN_MIXIN));

        // 自动巡览 + 悬停确认方案不再取消任何原版方法：无 setReturnValue / cancel / cancellable，
        // 也不再拦截左右方向键或渲染旧的上一张/下一张步进条。
        assertFalse(source.contains("cir.setReturnValue("), "界面 mixin 不再取消 mouseClicked 返回值");
        assertFalse(source.contains("ci.cancel()"), "界面 mixin 不再取消任何目标方法");
        assertFalse(source.contains("cancellable = true"), "不取消目标方法的注入不需要 cancellable = true");
        assertFalse(source.contains("keyPressed"), "不再拦截左右方向键（删掉 keyPressed 注入）");
        assertFalse(source.contains("hasStepper"), "步进条状态已移除");
        assertFalse(source.contains("StepperLayout"), "步进条布局已移除");
        assertFalse(source.contains("GLFW"), "不再依赖 GLFW 键值");
        assertFalse(source.contains("advancement_tour.previous"), "旧步进条文案键已移除");
        assertFalse(source.contains("advancement_tour.next"), "旧步进条文案键已移除");
        assertFalse(source.contains("dimblend$focusPending"), "旧的一次性 focusPending 布尔量必须移除");
        assertFalse(source.contains("import org.lwjgl"), "界面 mixin 不应再引用 LWJGL");

        // 每个 @Inject 都必须钉死 require = 1 / allow = 1。
        int injects = countOccurrences(source, "@Inject(");
        assertTrue(injects >= 8, "界面 mixin 的注入数量异常: " + injects);
        assertEquals(injects, countOccurrences(source, "require = 1"), "每个 @Inject 都必须 require = 1");
        assertEquals(injects, countOccurrences(source, "allow = 1"), "每个 @Inject 都必须 allow = 1");

        // 每帧 HEAD：开始帧悬停记录 + 自动巡览计时 + 定位；TAIL：结算帧悬停。
        assertTrue(source.contains("GuideAdvancementFocusState.beginRenderFrame()"),
                "render HEAD 必须调 beginRenderFrame() 开始一帧悬停记录");
        assertTrue(source.contains("GuideAdvancementFocusState.endRenderFrame()"),
                "render TAIL 必须调 endRenderFrame() 结算本帧悬停（清除一次性捕获/移除已离开的 suppressed 卡）");
        assertTrue(source.contains("GuideAdvancementFocusState.tickTour(Util.getMillis())"),
                "render HEAD 必须每帧用 Util.getMillis() 驱动自动巡览计时");
        assertTrue(source.contains("this.dimblend$focusCard(advanced)"),
                "tickTour 返回新卡片 id 时必须立即切页签并居中");
        int tickIdx = source.indexOf("GuideAdvancementFocusState.tickTour(Util.getMillis())");
        int focusCardIdx = source.indexOf("private boolean dimblend$focusCard(", tickIdx);
        assertTrue(focusCardIdx > tickIdx, "找不到 dimblend$focusCard");
        String tickBlock = source.substring(tickIdx, focusCardIdx);
        assertTrue(tickBlock.contains("this.dimblend$focusTracker.arm()"),
                "自动推进到 widget 尚未到达的卡片（focusCard 返回 false）必须重新 arm 待定位重试");
        assertTrue(tickBlock.contains("this.dimblend$retryPendingFocus()"), "render HEAD 仍要驱动待定位重试");
        String focusCardBody = source.substring(source.indexOf("private boolean dimblend$focusCard("));
        assertTrue(focusCardBody.contains("GuideAdvancementFocusState.markProgrammaticFocus()"),
                "主动定位聚焦成功（单卡自动居中 / 巡览切卡 / 迟到 widget）必须标记程序定位帧");

        // 用户交互立即停：mouseClicked / mouseDragged / mouseScrolled 三个注入 + stopTour。
        assertTrue(source.contains("method = \"mouseClicked(DDI)Z\""), "mouseClicked 注入");
        assertTrue(source.contains("method = \"mouseDragged(DDIDD)Z\""), "mouseDragged 注入（拖动内容视口）");
        assertTrue(source.contains("method = \"mouseScrolled(DDDD)Z\""), "mouseScrolled 注入（滚轮）");
        int clickIdx = source.indexOf("private void dimblend$stopTourOnClick(");
        int dragIdx = source.indexOf("private void dimblend$stopTourOnDrag(");
        int scrollIdx = source.indexOf("private void dimblend$stopTourOnScroll(");
        int userInterruptIdx = source.indexOf("private void dimblend$userInterruptedTour(");
        assertTrue(clickIdx > 0 && dragIdx > clickIdx && scrollIdx > dragIdx && userInterruptIdx > scrollIdx,
                "mouseClicked / mouseDragged / mouseScrolled 三个停止入口必须齐全");
        String clickBody = source.substring(clickIdx, dragIdx);
        String interruptBody = source.substring(userInterruptIdx, source.length());
        assertTrue(clickBody.contains("GuideAdvancementFocusState.stopTourOnMouseClick(button)"),
                "点击必须走按键无关的 stopTourOnMouseClick(button)，任意鼠标键都停止自动巡览");
        assertFalse(clickBody.contains("button == 0"), "Blocking #3：不得只在左键（button == 0）时停止巡览");
        assertTrue(clickBody.contains("this.dimblend$focusTracker.cancel()"), "用户点击后取消待定位");
        assertTrue(clickBody.contains("this.dimblend$tabAt(mouseX, mouseY) != null"), "手动点页签命中判定");
        assertTrue(source.contains("isMouseOver(guiLeft, guiTop, mouseX, mouseY)"),
                "手动点页签命中判定要与原版 mouseClicked 一致");
        assertTrue(interruptBody.contains("GuideAdvancementFocusState.stopTour()"),
                "拖动 / 滚轮必须立即停止自动巡览");
        assertTrue(interruptBody.contains("this.dimblend$focusTracker.cancel()"), "拖动 / 滚轮后取消待定位");

        // 静止指针悬停守卫（Blocking #2）：状态机字段 + 帧回调 + 程序定位标记。
        String state = stripComments(readSource(FOCUS_STATE));
        assertTrue(state.contains("captureInitialHoverThisFrame"), "必须记录一次性定位捕获标记");
        assertTrue(state.contains("hoveredThisFrame"), "必须记录本帧 drawHover 悬停到的卡片");
        assertTrue(state.contains("suppressedUntilLeave"), "必须记录等待指针离开的抑制集合");
        assertTrue(state.contains("public static void beginRenderFrame()"), "beginRenderFrame 入口");
        assertTrue(state.contains("public static void endRenderFrame()"), "endRenderFrame 入口");
        assertTrue(state.contains("public static void markProgrammaticFocus()"), "markProgrammaticFocus 入口");
        assertTrue(state.contains("public static boolean onHover("), "onHover 帧悬停状态机入口");
        assertTrue(state.contains("public static boolean stopTourOnMouseClick(int button)"),
                "stopTourOnMouseClick 必须按键无关");
        int onHoverIdx = state.indexOf("public static boolean onHover(");
        int acknowledgeIdx = state.indexOf("public static boolean acknowledgeHover(", onHoverIdx);
        assertTrue(acknowledgeIdx > onHoverIdx, "onHover 必须先于 acknowledgeHover 定义");
        String onHoverBody = state.substring(onHoverIdx, acknowledgeIdx);
        assertTrue(onHoverBody.indexOf("hoveredThisFrame.add(cardId)") < onHoverBody.indexOf("if (tourActive)"),
                "onHover 必须先记录本帧悬停，再判断巡览中不确认");
        assertTrue(onHoverBody.contains("if (captureInitialHoverThisFrame)")
                && onHoverBody.contains("suppressedUntilLeave.add(cardId)"),
                "程序定位首帧的悬停必须加入 suppressedUntilLeave 且不清除高亮");
        assertTrue(onHoverBody.contains("suppressedUntilLeave.contains(cardId)"),
                "指针离开前持续滞留在 suppressed 卡上必须继续等待");
        int endFrameIdx = state.indexOf("public static void endRenderFrame()");
        String endFrameBody = state.substring(endFrameIdx, state.indexOf("public static void markProgrammaticFocus()"));
        assertTrue(endFrameBody.contains("captureInitialHoverThisFrame = false"),
                "endRenderFrame 必须清除一次性捕获标记");
        assertTrue(endFrameBody.contains("suppressedUntilLeave.retainAll(hoveredThisFrame)"),
                "endRenderFrame 必须移除本帧未悬停（指针已离开）的 suppressed 卡");

        // 只读巡览徽标：N >= 2 自动推进中显示，不拦截任何点击。
        assertTrue(source.contains("GuideAdvancementFocusState.showTourBadge()"), "TAIL 只读徽标条件 showTourBadge()");
        assertTrue(source.contains("\"hud.dimblend_experience.advancement_tour.auto\""), "徽标文案键");
        assertTrue(source.contains("GuideAdvancementFocusMath.tourBadgeLayout("), "徽标布局走纯函数 tourBadgeLayout");
        assertTrue(source.contains("GuideAdvancementFocusState.position()")
                && source.contains("GuideAdvancementFocusState.count()"), "徽标显示 x/N");

        // 定位链路（保持原契约）。
        assertTrue(source.contains("this.advancements.setSelectedTab(rootHolder, false)"),
                "定位卡片必须同步客户端选中页签（不重复告诉服务端）");
        assertTrue(source.contains("AdvancementPageLayout.preparedSlot(rootId)"),
                "定位卡片必须用 preparedSlot 同步 tabPage");
        assertTrue(source.contains("tab instanceof GuideFocusableTab focusable"), "页签居中走 GuideFocusableTab 鸭子接口");
        assertTrue(source.contains("method = \"onAddAdvancementTask(Lnet/minecraft/advancements/AdvancementNode;)V\""),
                "onAddAdvancementTask 到达时也要重试定位（迟到 widget 场景）");

        // removed()：取消待定位 + 停止巡览 + 结束会话（保留 unseenHighlights）。
        assertTrue(source.contains("method = \"removed()V\""), "必须在 removed() 注入清理");
        int removedIdx = source.indexOf("private void dimblend$endFocusSession(");
        int focusCardMethodIdx = source.indexOf("private boolean dimblend$focusCard(");
        assertTrue(removedIdx > 0 && focusCardMethodIdx > removedIdx, "找不到 removed 清理方法");
        String removedBody = source.substring(removedIdx, focusCardMethodIdx);
        assertTrue(removedBody.contains("this.dimblend$focusTracker.cancel()"), "removed() 必须取消待定位");
        assertTrue(removedBody.contains("GuideAdvancementFocusState.stopTour()"), "removed() 必须停止自动巡览");
        assertTrue(removedBody.contains("GuideAdvancementFocusState.endSession()"), "removed() 必须结束会话（不清高亮）");
        assertFalse(removedBody.contains("onLogout()"), "界面关闭不能在 removed() 清空待确认高亮");

        // 生命周期（保持原契约）：init 确认后才快照未读；待定位走可持续重试的 tracker。
        assertTrue(source.contains("GuideUnreadOpenGate.confirmInit(this)"),
                "只有在 AdvancementsScreen.init() 真正执行（且是登记的同一实例）后才结算未读清空");
        int confirmIdx = source.indexOf("GuideUnreadOpenGate.confirmInit(this)");
        int initCallIdx = source.indexOf("GuideUnreadClient.onAdvancementsScreenInit()");
        assertTrue(initCallIdx > confirmIdx, "onAdvancementsScreenInit 必须在 confirmInit() 为真之后调用");
        assertTrue(source.contains("GuideAdvancementFocusTracker dimblend$focusTracker"),
                "待定位状态必须用 GuideAdvancementFocusTracker 重试状态机");
        assertTrue(source.contains("this.dimblend$focusTracker.arm()"), "init 后必须武装首帧定位");
        assertTrue(source.contains("this.dimblend$focusTracker.tryStep(focused)"), "每帧/树更新必须重试定位");
        assertTrue(source.contains("this.dimblend$focusTracker.cancel()"), "交互 / removed 必须取消待定位");
    }

    @Test
    void widgetAndTabMixinsDrawHighlightsAndConfirmHover() throws IOException {
        String widget = stripComments(readSource(WIDGET_MIXIN));
        assertTrue(widget.contains("method = \"draw(Lnet/minecraft/client/gui/GuiGraphics;II)V\""),
                "高亮注入 AdvancementWidget.draw");
        assertTrue(widget.contains("at = @At(\"RETURN\")"), "高亮在 widget 绘制完成后叠加（同 pose / scissor 内）");
        assertTrue(widget.contains("Util.getMillis()"), "呼吸 alpha 必须随 Util.getMillis() 时间推进");
        assertTrue(widget.contains("GuideAdvancementFocusState.isTourActive()")
                && widget.contains("GuideAdvancementFocusState.isCurrent(cardId)"),
                "自动巡览当前卡（tourActive && isCurrent）画明亮金框");
        assertTrue(widget.contains("GuideAdvancementFocusState.isAwaitingHover(cardId)"),
                "否则按 isAwaitingHover 画等待悬停确认的醒目高亮环");
        assertTrue(widget.contains("GuideAdvancementFocusMath.currentHighlightAlpha(now)"), "当前卡脉冲 alpha");
        assertTrue(widget.contains("GuideAdvancementFocusMath.awaitingHighlightAlpha(now)"), "等待悬停确认脉冲 alpha");
        assertFalse(widget.contains("GuideAdvancementFocusState.isActive()"),
                "高亮不再只看会话是否活跃（跨界面关闭保留的待确认高亮也要画）");
        assertFalse(widget.contains("otherHighlightAlpha"), "旧的弱高亮 otherHighlightAlpha 已移除");

        // 悬停确认：drawHover HEAD 交给状态机 onHover（帧守卫后再决定是否 acknowledgeHover）。
        assertTrue(widget.contains("method = \"drawHover(Lnet/minecraft/client/gui/GuiGraphics;IIFII)V\""),
                "悬停确认注入 AdvancementWidget.drawHover（原版只在 isMouseOver 时调用）");
        int hoverIdx = widget.indexOf("private void dimblend$acknowledgeHover(");
        assertTrue(hoverIdx > 0, "找不到悬停确认注入方法");
        int hoverInjectIdx = widget.lastIndexOf("@Inject", hoverIdx);
        String hoverAnnotation = widget.substring(hoverInjectIdx, hoverIdx);
        assertTrue(hoverAnnotation.contains("at = @At(\"HEAD\")"), "在 drawHover HEAD 上报悬停");
        assertTrue(hoverAnnotation.contains("require = 1") && hoverAnnotation.contains("allow = 1"),
                "drawHover 注入必须 require = 1 / allow = 1");
        int hoverMethodEnd = widget.indexOf("private static void dimblend$drawCurrentFrame(", hoverIdx);
        String hoverBody = widget.substring(hoverIdx, hoverMethodEnd > hoverIdx ? hoverMethodEnd : widget.length());
        assertTrue(hoverBody.contains("GuideAdvancementFocusState.onHover(this.advancementNode.holder().id())"),
                "drawHover HEAD 必须把本帧悬停卡 id 交给 onHover 状态机（静止指针守卫）");
        assertFalse(hoverBody.contains("GuideAdvancementFocusState.acknowledgeHover("),
                "widget mixin 不得直接 acknowledgeHover，必须先过 onHover 的按帧守卫");

        int widgetInjects = countOccurrences(widget, "@Inject(");
        assertEquals(widgetInjects, countOccurrences(widget, "require = 1"), "widget mixin 每个 @Inject require = 1");
        assertEquals(widgetInjects, countOccurrences(widget, "allow = 1"), "widget mixin 每个 @Inject allow = 1");

        String tab = stripComments(readSource(TAB_MIXIN));
        assertTrue(tab.contains("implements GuideFocusableTab"), "页签 mixin 实现 GuideFocusableTab 鸭子接口");
        assertTrue(tab.contains("GuideAdvancementFocusMath.centeredScroll("), "居中滚动走纯函数 centeredScroll");
        assertTrue(tab.contains("this.centered = true;"), "必须置 centered = true，避免原版首次绘制覆盖 scroll");
        assertTrue(tab.contains("GuideAdvancementFocusMath.scroll("),
                "手动拖动必须接管为聚焦范围（第 0 列正滚动不瞬移、短轴可拖）");
        assertTrue(tab.contains("method = \"scroll(DD)V\""), "滚动接管在 AdvancementTab.scroll");
        assertTrue(tab.contains("GuideAdvancements.isGuideRoot(this.rootNode)"),
                "滚动接管只作用于指南页签（DBL 页签由 AdvancementTabDblMixin 管）");
        int scrollMethodIdx = tab.indexOf("private void dimblend$scrollFromFocused(");
        assertTrue(scrollMethodIdx > 0, "找不到滚动接管方法");
        String scrollBody = tab.substring(scrollMethodIdx);
        assertTrue(scrollBody.contains("GuideAdvancementFocusState.stopTour()"),
                "指南页签一被手动拖动 / 滚轮滚动就立即停止自动巡览");
        assertTrue(tab.contains("GuideAdvancementFocusState.stopTour()"),
                "tab mixin 必须调用 stopTour");
    }

    @Test
    void tourBadgeLabelExistsInAllThreeLanguagesAndOldStepperLabelsAreGone() throws IOException {
        JsonObject zhCn = lang("zh_cn");
        JsonObject zhTw = lang("zh_tw");
        JsonObject enUs = lang("en_us");
        String key = "hud.dimblend_experience.advancement_tour.auto";
        for (JsonObject lang : List.of(zhCn, zhTw, enUs)) {
            assertNotNull(lang.get(key), "缺自动巡览徽标文案: " + key);
            String label = lang.get(key).getAsString();
            assertFalse(label.isBlank(), "自动巡览徽标文案为空: " + key);
            assertEquals(2, countOccurrences(label, "%s"), "徽标文案必须有两个占位符（位置 / 总数）: " + label);
            assertNull(lang.get("hud.dimblend_experience.advancement_tour.previous"), "旧「上一个」步进文案必须移除");
            assertNull(lang.get("hud.dimblend_experience.advancement_tour.next"), "旧「下一个」步进文案必须移除");
        }
        assertTrue(zhCn.get(key).getAsString().startsWith("自动巡览"), "简中文案");
        assertTrue(zhTw.get(key).getAsString().startsWith("自動導覽"), "繁中文案");
        assertTrue(enUs.get(key).getAsString().startsWith("Auto tour"), "英文文案");
    }

    private static List<String> names(JsonArray array) {
        List<String> names = new ArrayList<>();
        for (JsonElement element : array) {
            names.add(element.getAsString());
        }
        return names;
    }

    private static JsonObject lang(String locale) throws IOException {
        return JsonParser.parseString(readSource(
                "src/main/resources/assets/dimblend_experience/lang/" + locale + ".json")).getAsJsonObject();
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int index = text.indexOf(needle, from);
            if (index < 0) {
                return count;
            }
            count++;
            from = index + needle.length();
        }
    }

    private static String readSource(String relativePath) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        Path direct = moduleRoot.resolve(relativePath);
        Path resolved = Files.isRegularFile(direct) ? direct : moduleRoot.resolve("dimblend-experience").resolve(relativePath);
        assertTrue(Files.isRegularFile(resolved), "找不到源码文件: " + resolved);
        return Files.readString(resolved, StandardCharsets.UTF_8);
    }

    /** 去掉行/块注释，避免注释里的示例文字干扰断言。 */
    private static String stripComments(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        int n = raw.length();
        while (i < n) {
            char c = raw.charAt(i);
            if (c == '/' && i + 1 < n && raw.charAt(i + 1) == '/') {
                while (i < n && raw.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && raw.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(raw.charAt(i) == '*' && raw.charAt(i + 1) == '/')) {
                    i++;
                }
                i += 2;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}