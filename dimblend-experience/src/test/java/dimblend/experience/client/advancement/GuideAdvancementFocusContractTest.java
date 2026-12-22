package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * 未读指南卡（打开只跳最新 + 悬停确认高亮 + 第一页页签未读标记 + 「关键进度」提示）的静态契约：
 * <ol>
 *   <li>三支客户端 mixin 只注册在 {@code dimblend_experience.mixins.json} 的 {@code client} 段，
 *       绝不能进 common {@code mixins} 段（专用服务端安全）。</li>
 *   <li>Blocking #6（打开界面不再清空服务端未读）：{@code GuideUnreadClient.onAdvancementsScreenInit}
 *       仍先用 {@code unreadNewestFirst()} 开启会话，再只调 {@code onAdvancementsOpened()} 收起 HUD，
 *       不发任何全清包；悬停确认成功通过无 MC 依赖回调发单卡 {@code AcknowledgeGuideUnreadPayload} 并清 HUD；
 *       收到 S2C 同步时 {@code animateReplace=false} 走 {@code syncFromServer} 权威水合、
 *       {@code animateReplace=true} 走 {@code mergeUnlocked} 合并新解锁卡；登出调用 {@code onLogout()}
 *       （清空待确认高亮 + 结束会话），界面关闭只调 {@code endSession()}。</li>
 *   <li>服务端 {@code GuideUnreadNetwork} 只注册单卡确认包（不再注册全清包），确认只从持久未读队列
 *       {@code without(cardId)} 移除合法指南卡；{@code GuideUnreadEvents} 保持登录/重生/换维度权威同步
 *       （false）、解锁（true）与撤销（false）。</li>
 *   <li>界面 mixin：彻底移除自动巡览（无 {@code tickTour} / {@code stopTour} / 徽标 / 拖动滚轮停巡览注入），
 *       不取消任何目标方法；{@code render} HEAD 只开始帧悬停记录并驱动待定位重试；{@code renderWindow} TAIL
 *       给当前页所有未读指南页签画右上角脉动琥珀金标记（z 抬升 200）；{@code mouseClicked} 只在待定位期间点到
 *       当前页页签时取消 pending，{@code dimblend$tabAt} 带 {@code getPage() == tabPage} 过滤；
 *       {@code removed()} 清理会话。</li>
 *   <li>状态类：无任何轮播状态，{@code unseenHighlights} 为最新在前的有序集合，{@code current()} 返回其最前
 *       （最新未看），重开界面仍跳最新未看；{@code isTabUnread} / {@code unseenCountInTab} 基于
 *       {@code unseenHighlights} 与 {@code cardTabOf} 派生。</li>
 *   <li>widget mixin：{@code draw} RETURN 统一画「等待悬停确认」高亮环（无巡览金框分支）；
 *       {@code drawHover} HEAD 上报 {@code onHover}。</li>
 *   <li>页签 mixin：拖动/滚轮（{@code scroll}）保留聚焦范围滚动，不再调用 {@code stopTour}。</li>
 *   <li>三语解锁提示改为「关键进度」，废弃的自动巡览徽标文案已从三语删除。</li>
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
    private static final String FOCUS_MATH =
            "src/main/java/dimblend/experience/client/advancement/GuideAdvancementFocusMath.java";
    private static final String UNREAD_HUD =
            "src/main/java/dimblend/experience/client/advancement/GuideUnreadHud.java";
    private static final String UNREAD_NETWORK =
            "src/main/java/dimblend/experience/advancement/guide/GuideUnreadNetwork.java";
    private static final String ACK_PAYLOAD =
            "src/main/java/dimblend/experience/advancement/guide/AcknowledgeGuideUnreadPayload.java";
    private static final String UNREAD_EVENTS =
            "src/main/java/dimblend/experience/advancement/guide/GuideUnreadEvents.java";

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
    void unreadClientSnapshotsBeforeHidingAndOnlyAcknowledgesConfirmedCards() throws IOException {
        String source = stripComments(readSource(UNREAD_CLIENT));
        String snapshot = "GuideAdvancementFocusState.beginSession(GuideUnreadHud.unreadNewestFirst())";
        int snapshotIndex = source.indexOf(snapshot);
        int hideIndex = source.indexOf("GuideUnreadHud.onAdvancementsOpened()");
        assertTrue(snapshotIndex >= 0, "onAdvancementsScreenInit 必须用 newest-first 快照开启会话（不再传巡览起始时刻）");
        assertTrue(hideIndex > snapshotIndex, "快照必须先于 onAdvancementsOpened() 收起 HUD");
        assertFalse(source.contains("tickTour"), "未读客户端不再驱动自动巡览");

        // Blocking #6：打开界面只收起 HUD，不再发送全清包（服务端持久未读只能按单卡确认移除）。
        assertFalse(source.contains("ClearGuideUnreadPayload"), "打开界面不再发送全清未读包");
        assertFalse(source.contains("guide_unread_clear"), "旧的全清包 id 不得再出现在客户端");
        int initIdx = source.indexOf("public static void onAdvancementsScreenInit()");
        int tickIdx = source.indexOf("public static void onClientTick(", initIdx);
        assertTrue(initIdx > 0 && tickIdx > initIdx, "找不到 onAdvancementsScreenInit / onClientTick");
        String initBody = source.substring(initIdx, tickIdx);
        assertTrue(initBody.contains(snapshot), "init 确认后先用 unreadNewestFirst 开启会话");
        assertTrue(initBody.contains("GuideUnreadHud.onAdvancementsOpened()"), "init 确认后只收起左上 HUD");
        assertFalse(initBody.contains("sendToServer"), "打开界面不得向服务端发送任何清空包");
        assertFalse(initBody.contains("PacketDistributor"), "打开界面不得触碰网络层");

        // 悬停确认成功（通过静止指针守卫且真正移除）才通过无 MC 依赖回调发单卡 ack + 清 HUD 残留。
        assertTrue(source.contains("GuideAdvancementFocusState.setAcknowledgeCallback(GuideUnreadClient::acknowledgeCard)"),
                "必须注册悬停确认成功后的单卡 ack 回调");
        int ackIdx = source.indexOf("private static void acknowledgeCard(");
        assertTrue(ackIdx > 0, "找不到 acknowledgeCard 回调实现");
        String ackBody = source.substring(ackIdx, source.indexOf("public static void onToastAdd(", ackIdx) > ackIdx
                ? source.indexOf("public static void onToastAdd(", ackIdx) : source.length());
        assertTrue(ackBody.contains("GuideUnreadHud.onCardAcknowledged(cardId)"),
                "悬停确认回调必须同步移除 HUD 里残留的该卡");
        assertTrue(ackBody.contains("PacketDistributor.sendToServer(new AcknowledgeGuideUnreadPayload(cardId))"),
                "悬停确认回调必须发送单卡 AcknowledgeGuideUnreadPayload");
        assertFalse(ackBody.contains("ClearGuideUnreadPayload"), "单卡确认回调不得退化为全清包");

        // 生命周期硬化（Blocking #5）：Opening 只登记待确认打开，不快照、不清空。
        int openingIndex = source.indexOf("public static void onScreenOpening(");
        int initPostIndex = source.indexOf("public static void onScreenInitPost(");
        assertTrue(openingIndex >= 0 && initPostIndex > openingIndex, "保留 onScreenOpening / onScreenInitPost");
        String openingBody = source.substring(openingIndex, initPostIndex);
        assertFalse(openingBody.contains("beginSession("), "Opening 里不能开启会话（打开可能被取消/替换）");
        assertFalse(openingBody.contains("onAdvancementsOpened()"), "Opening 里不能收起 HUD（打开可能被取消/替换）");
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
                "登出必须调 onLogout()（清空客户端内存待确认高亮）");
        assertFalse(logoutBody.contains("GuideAdvancementFocusState.endSession()"),
                "登出不能只调 endSession()（那会保留未悬停确认的高亮）");
    }

    @Test
    void unreadHudOnSyncHydratesFocusStateAndRemovesAcknowledgedCards() throws IOException {
        String hud = stripComments(readSource(UNREAD_HUD));
        int syncIdx = hud.indexOf("public static void onSync(GuideUnreadSyncPayload payload)");
        int obscuredIdx = hud.indexOf("public static void setObscured(", syncIdx);
        assertTrue(syncIdx > 0 && obscuredIdx > syncIdx, "找不到 GuideUnreadHud.onSync");
        String syncBody = hud.substring(syncIdx, obscuredIdx);
        int ifIdx = syncBody.indexOf("if (payload.animateReplace())");
        int mergeIdx = syncBody.indexOf("GuideAdvancementFocusState.mergeUnlocked(newestFirst)");
        int hydrateIdx = syncBody.indexOf("GuideAdvancementFocusState.syncFromServer(newestFirst)");
        assertTrue(ifIdx >= 0 && mergeIdx > ifIdx && hydrateIdx > mergeIdx,
                "onSync 必须按 animateReplace 路由：true → mergeUnlocked（新解锁），false → syncFromServer（权威水合）");
        assertTrue(syncBody.contains("List<ResourceLocation> newestFirst = newestFirst(payload.unread())"),
                "同步给聚焦状态前必须把服务端 oldest-first 列表翻成 newest-first");
        // Blocking #4：HUD 状态机更新前同样过滤掉仍在等待服务端落定确认的 pendingAcks 卡片。
        assertTrue(syncBody.contains("STATE.sync(GuideAdvancementFocusState.withoutPendingAcks(payload.unread())"),
                "onSync 更新 HUD 状态机前必须过滤 pendingAcks 卡片（防止过期新解锁列表复活刚确认的旧卡）");
        assertTrue(hud.contains("static List<ResourceLocation> newestFirst("),
                "HUD 必须提供 newestFirst 纯转换函数");

        int ackIdx = hud.indexOf("public static void onCardAcknowledged(");
        int resetIdx = hud.indexOf("public static void reset()", ackIdx);
        assertTrue(ackIdx > 0 && resetIdx > ackIdx, "找不到 onCardAcknowledged");
        String ackBody = hud.substring(ackIdx, resetIdx);
        assertTrue(ackBody.contains("STATE.acknowledge(cardId, Util.getMillis())"),
                "HUD 单卡确认必须从 HUD 状态机移除该卡（防止重开前残留）");
    }

    @Test
    void serverNetworkAcknowledgesSingleGuideCardAndNeverClearsAll() throws IOException {
        String payload = stripComments(readSource(ACK_PAYLOAD));
        assertTrue(payload.contains("public record AcknowledgeGuideUnreadPayload(ResourceLocation cardId)"),
                "单卡确认载荷必须携带 cardId");
        assertTrue(payload.contains("\"guide_unread_ack\""), "单卡确认包使用独立 id guide_unread_ack");
        assertTrue(payload.contains("ResourceLocation.STREAM_CODEC"), "cardId 用 ResourceLocation.STREAM_CODEC 编解码");

        String network = stripComments(readSource(UNREAD_NETWORK));
        assertTrue(network.contains(
                        "registrar.playToServer(AcknowledgeGuideUnreadPayload.TYPE, AcknowledgeGuideUnreadPayload.STREAM_CODEC"),
                "网络层必须注册单卡确认 C2S 包");
        assertFalse(network.contains("ClearGuideUnreadPayload"), "网络层不得再注册/引用全清包");
        assertFalse(network.contains("guide_unread_clear"), "网络层不得保留全清包 id");

        int regIdx = network.indexOf("public static void onRegisterPayloads(");
        int pureAckIdx = network.indexOf("public static GuideUnreadData acknowledge(", regIdx);
        assertTrue(regIdx > 0 && pureAckIdx > regIdx, "找不到 onRegisterPayloads / acknowledge");
        String regBody = network.substring(regIdx, pureAckIdx);
        assertTrue(regBody.contains("acknowledge(player, payload.cardId())"),
                "服务端收到单卡确认只按 cardId 单卡移除");
        assertFalse(regBody.contains("PacketDistributor"), "C2S 处理不直接发包（权威回包收在 acknowledge 内部）");
        assertFalse(regBody.contains("GuideUnreadData.EMPTY"), "C2S 处理不得把整个未读队列清空");

        int pureEnd = network.indexOf("public static boolean acknowledge(ServerPlayer", pureAckIdx);
        assertTrue(pureEnd > pureAckIdx, "找不到纯数据 acknowledge 与在线玩家 acknowledge");
        String pureBody = network.substring(pureAckIdx, pureEnd);
        assertTrue(pureBody.contains("GuideAdvancements.isGuideCard(cardId)"), "只接受合法指南卡 id");
        assertTrue(pureBody.contains("current.without(cardId)"), "只从持久未读队列移除被确认的那一张");
        String playerBody = network.substring(pureEnd, network.indexOf("public static void send(", pureEnd));
        assertTrue(playerBody.contains("boolean changed = !next.equals(current)"), "未变化时不得写回 attachment");
        int setDataIdx = playerBody.indexOf("player.setData(GuideUnreadAttachments.UNREAD.get(), next)");
        int ackSendIdx = playerBody.indexOf("send(player, next.unread(), false)");
        assertTrue(setDataIdx >= 0, "变化时写回 UNREAD attachment");
        assertTrue(ackSendIdx > setDataIdx,
                "Blocking #4：单卡确认处理后必须回发不含该卡的 animateReplace=false 权威同步（在写回 attachment 之后）");

        String events = stripComments(readSource(UNREAD_EVENTS));
        for (String listener : List.of("onLoggedIn", "onRespawn", "onChangedDimension")) {
            assertTrue(events.contains(listener), "必须保留服务端同步入口 " + listener);
        }
        assertTrue(events.contains("GuideUnreadNetwork.send(player, next.unread(), true)"),
                "解锁新卡同步必须 animateReplace=true");
        assertTrue(events.contains("GuideUnreadNetwork.send(player, next.unread(), false)"),
                "撤销成就移除同步必须 animateReplace=false");
        assertTrue(events.contains("GuideUnreadNetwork.send(player, data.unread(), false)"),
                "登录/重生/换维度权威同步必须 animateReplace=false");
        assertFalse(events.contains("GuideUnreadData.EMPTY"), "服务端事件不得整体清空未读");
    }

    @Test
    void screenMixinFocusesNewestDrawsTabMarkersAndNeverCancelsVanilla() throws IOException {
        String source = stripComments(readSource(SCREEN_MIXIN));

        // 不再取消任何原版方法：无 setReturnValue / cancel / cancellable，也不再拦截左右方向键。
        assertFalse(source.contains("cir.setReturnValue("), "界面 mixin 不取消 mouseClicked 返回值");
        assertFalse(source.contains("ci.cancel()"), "界面 mixin 不取消任何目标方法");
        assertFalse(source.contains("cancellable = true"), "不取消目标方法的注入不需要 cancellable = true");
        assertFalse(source.contains("keyPressed"), "不拦截左右方向键");
        assertFalse(source.contains("hasStepper"), "步进条状态已移除");
        assertFalse(source.contains("StepperLayout"), "步进条布局已移除");
        assertFalse(source.contains("GLFW"), "不再依赖 GLFW 键值");
        assertFalse(source.contains("advancement_tour.previous"), "旧步进条文案键已移除");
        assertFalse(source.contains("advancement_tour.next"), "旧步进条文案键已移除");
        assertFalse(source.contains("dimblend$focusPending"), "旧的一次性 focusPending 布尔量必须移除");
        assertFalse(source.contains("import org.lwjgl"), "界面 mixin 不应再引用 LWJGL");

        // 自动轮播 / 巡览徽标 / 交互停巡览必须彻底移除。
        assertFalse(source.contains("tickTour"), "自动巡览计时必须移除");
        assertFalse(source.contains("stopTour"), "停巡览入口必须移除");
        assertFalse(source.contains("isTourActive"), "巡览状态必须移除");
        assertFalse(source.contains("showTourBadge"), "巡览徽标条件必须移除");
        assertFalse(source.contains("tourBadgeLayout"), "巡览徽标布局必须移除");
        assertFalse(source.contains("advancement_tour"), "废弃的自动巡览文案键必须移除");
        assertFalse(source.contains("dimblend$renderTourBadge"), "巡览徽标渲染方法必须移除");
        assertFalse(source.contains("COLOR_BADGE"), "巡览徽标配色常量必须移除");
        assertFalse(source.contains("mouseDragged"), "不再有拖动停巡览注入");
        assertFalse(source.contains("mouseScrolled"), "不再有滚轮停巡览注入");
        assertFalse(source.contains("userInterruptedTour"), "停巡览辅助方法必须移除");
        assertFalse(source.contains("position()"), "巡览 x/N 位置展示必须移除");
        assertFalse(source.contains("isCurrent("), "巡览当前卡概念必须移除");

        // 每个 @Inject 都必须钉死 require = 1 / allow = 1。
        int injects = countOccurrences(source, "@Inject(");
        assertTrue(injects >= 7, "界面 mixin 的注入数量异常: " + injects);
        assertEquals(injects, countOccurrences(source, "require = 1"), "每个 @Inject 都必须 require = 1");
        assertEquals(injects, countOccurrences(source, "allow = 1"), "每个 @Inject 都必须 allow = 1");

        // render HEAD：开始帧悬停记录 + 待定位重试（只定位最新解锁卡）；TAIL：结算帧悬停。
        assertTrue(source.contains("GuideAdvancementFocusState.beginRenderFrame()"),
                "render HEAD 必须调 beginRenderFrame() 开始一帧悬停记录");
        assertTrue(source.contains("GuideAdvancementFocusState.endRenderFrame()"),
                "render TAIL 必须调 endRenderFrame() 结算本帧悬停（清除一次性捕获/移除已离开的 suppressed 卡）");
        int headIdx = source.indexOf("private void dimblend$beginFocusFrame(");
        int headEnd = source.indexOf("private void dimblend$endRenderFrame(", headIdx);
        assertTrue(headIdx > 0 && headEnd > headIdx, "找不到 render HEAD 注入方法");
        String headBody = source.substring(headIdx, headEnd);
        assertTrue(headBody.contains("GuideAdvancementFocusState.beginRenderFrame()"), "render HEAD 必须开始一帧");
        assertTrue(headBody.contains("this.dimblend$retryPendingFocus()"), "render HEAD 必须驱动待定位重试");
        assertFalse(headBody.contains("tickTour"), "render HEAD 不再驱动自动轮播");
        String focusCardBody = source.substring(source.indexOf("private boolean dimblend$focusCard("));
        assertTrue(focusCardBody.contains("GuideAdvancementFocusState.markProgrammaticFocus()"),
                "主动定位聚焦成功（打开自动居中最新卡 / 迟到 widget）必须标记程序定位帧");
        int retryIdx = source.indexOf("private void dimblend$retryPendingFocus(");
        int retryEnd = source.indexOf("private void dimblend$renderTabUnreadMarkers(", retryIdx);
        assertTrue(retryIdx > 0 && retryEnd > retryIdx, "找不到 dimblend$retryPendingFocus");
        assertTrue(source.substring(retryIdx, retryEnd)
                        .contains("this.dimblend$focusCard(GuideAdvancementFocusState.current())"),
                "待定位重试只聚焦 current()（当前最新未看卡）");

        // renderWindow TAIL：第一页所有仍有未读指南卡的页签右上角画标记。
        assertTrue(source.contains("method = \"renderWindow(Lnet/minecraft/client/gui/GuiGraphics;II)V\""),
                "页签未读标记必须注入 renderWindow(GuiGraphics;II)V");
        int rwIdx = source.indexOf("private void dimblend$renderTabUnreadMarkers(");
        assertTrue(rwIdx > 0, "找不到页签未读标记注入方法");
        int rwInjectIdx = source.lastIndexOf("@Inject", rwIdx);
        String rwAnnotation = source.substring(rwInjectIdx, rwIdx);
        assertTrue(rwAnnotation.contains("at = @At(\"TAIL\")"),
                "页签未读标记在 renderWindow TAIL 绘制（页签与 renderFakeItem 图标都已画完）");
        assertTrue(rwAnnotation.contains("require = 1") && rwAnnotation.contains("allow = 1"),
                "renderWindow 注入必须 require = 1 / allow = 1");
        int rwEnd = source.indexOf("private void dimblend$drawTabUnreadMarker(", rwIdx);
        assertTrue(rwEnd > rwIdx, "找不到页签未读标记绘制方法");
        String rwBody = source.substring(rwIdx, rwEnd);
        assertTrue(rwBody.contains("tab.getPage() != tabPage"), "只处理当前页（tabPage）的页签");
        assertTrue(rwBody.contains("GuideAdvancements.tabOf(tab.getRootNode().holder().id())"),
                "用页签根 id 映射指南页签 key（非指南页签跳过）");
        assertTrue(rwBody.contains("GuideAdvancementFocusState.isTabUnread(tabKey)"),
                "按未读集合判定页签是否显示未读标记");
        assertTrue(rwBody.contains("tab.getIndex()"), "用页签槽位 index 计算 ABOVE 坐标");
        assertTrue(rwBody.contains("GuideAdvancementFocusMath.tabUnreadMarker("),
                "页签标记坐标走纯函数 tabUnreadMarker");
        assertTrue(rwBody.contains("index < 0 || index >= GuideAdvancementFocusMath.TAB_ABOVE_MAX_SLOTS"),
                "ABOVE 槽位范围检查");
        int markerEnd = source.indexOf("private void dimblend$cancelPendingFocusOnTabClick(", rwEnd);
        assertTrue(markerEnd > rwEnd, "找不到页签未读标记绘制方法结尾");
        String markerBody = source.substring(rwEnd, markerEnd);
        assertTrue(markerBody.contains("graphics.pose().pushPose()") && markerBody.contains("graphics.pose().popPose()"),
                "页签标记必须成对 pushPose / popPose");
        assertTrue(markerBody.contains("graphics.pose().translate(0.0F, 0.0F, 200.0F)"),
                "z 抬升 200，确保标记画在 renderFakeItem 物品图标（z≈150）之上");
        assertTrue(markerBody.contains("GuideAdvancementFocusMath.awaitingHighlightAlpha(now)"),
                "未读标记随 1.2 秒脉冲呼吸");
        assertTrue(markerBody.contains("TAB_UNREAD_MARKER_BORDER_RGB")
                        && markerBody.contains("TAB_UNREAD_MARKER_FILL_RGB")
                        && markerBody.contains("TAB_UNREAD_MARKER_HIGHLIGHT_RGB"),
                "琥珀金底 + 亮金高光 + 深色 1px 描边配色必须与 HUD 徽标统一");

        // mouseClicked：只在待定位期间手动点当前页页签时取消 pending；不再有 stopTour 分支。
        assertTrue(source.contains("method = \"mouseClicked(DDI)Z\""), "mouseClicked 注入");
        assertFalse(source.contains("stopTourOnMouseClick"), "点击停巡览逻辑必须移除");
        int clickIdx = source.indexOf("private void dimblend$cancelPendingFocusOnTabClick(");
        int tabAtIdx = source.indexOf("private AdvancementTab dimblend$tabAt(");
        int removedIdx = source.indexOf("private void dimblend$endFocusSession(");
        assertTrue(clickIdx > 0 && tabAtIdx > clickIdx && removedIdx > tabAtIdx, "找不到 mouseClicked / tabAt / removed 注入");
        String clickBody = source.substring(clickIdx, tabAtIdx);
        assertTrue(clickBody.contains("this.dimblend$focusTracker.isPending()"), "只在待定位期间响应页签点击");
        assertTrue(clickBody.contains("this.dimblend$tabAt(mouseX, mouseY) != null"), "手动点页签命中判定");
        assertTrue(clickBody.contains("this.dimblend$focusTracker.cancel()"), "用户点击页签后取消待定位");
        assertFalse(clickBody.contains("button == 0"), "取消待定位与具体鼠标按键无关");
        String tabAtBody = source.substring(tabAtIdx, removedIdx);
        assertTrue(tabAtBody.contains("tab.getPage() == tabPage"),
                "dimblend$tabAt 必须与原版 NeoForge mouseClicked 一致按当前页（tabPage）过滤");
        assertTrue(tabAtBody.contains("tab.isMouseOver(guiLeft, guiTop, mouseX, mouseY)"),
                "手动点页签命中判定要与原版 mouseClicked 一致");

        // removed()：取消待定位 + 结束会话（保留 unseenHighlights）；不再调用 stopTour。
        assertTrue(source.contains("method = \"removed()V\""), "必须在 removed() 注入清理");
        String removedBody = source.substring(removedIdx, source.indexOf("private boolean dimblend$focusCard("));
        assertTrue(removedBody.contains("this.dimblend$focusTracker.cancel()"), "removed() 必须取消待定位");
        assertFalse(removedBody.contains("stopTour"), "removed() 不再调用 stopTour");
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
        assertTrue(source.contains("method = \"onAddAdvancementTask(Lnet/minecraft/advancements/AdvancementNode;)V\""),
                "onAddAdvancementTask 到达时也要重试定位（迟到 widget 场景）");
        assertTrue(source.contains("this.advancements.setSelectedTab(rootHolder, false)"),
                "定位卡片必须同步客户端选中页签（不重复告诉服务端）");
        assertTrue(source.contains("AdvancementPageLayout.preparedSlot(rootId)"),
                "定位卡片必须用 preparedSlot 同步 tabPage");
        assertTrue(source.contains("tab instanceof GuideFocusableTab focusable"), "页签居中走 GuideFocusableTab 鸭子接口");
    }

    @Test
    void focusStateHasNoTourAndDerivesTabUnreadFromUnseenHighlights() throws IOException {
        String state = stripComments(readSource(FOCUS_STATE));

        // 轮播状态 / 方法必须彻底移除。
        assertFalse(state.contains("TOUR_DWELL_MS"), "自动巡览停留常量必须移除");
        assertFalse(state.contains("tourActive"), "巡览状态字段/分支必须移除");
        assertFalse(state.contains("cardShownAtMillis"), "巡览计时字段必须移除");
        assertFalse(state.contains("tickTour"), "自动巡览推进方法必须移除");
        assertFalse(state.contains("stopTour"), "停巡览入口必须移除");
        assertFalse(state.contains("isTourActive"), "isTourActive 必须移除");
        assertFalse(state.contains("showTourBadge"), "showTourBadge 必须移除");
        assertFalse(state.contains("isCurrent"), "isCurrent 必须移除");
        assertFalse(state.contains("position()"), "position() 必须移除");

        // 静止指针悬停守卫（Blocking #2）：状态机字段 + 帧回调 + 程序定位标记。
        assertTrue(state.contains("captureInitialHoverThisFrame"), "必须记录一次性定位捕获标记");
        assertTrue(state.contains("hoveredThisFrame"), "必须记录本帧 drawHover 悬停到的卡片");
        assertTrue(state.contains("suppressedUntilLeave"), "必须记录等待指针离开的抑制集合");
        assertTrue(state.contains("public static void beginRenderFrame()"), "beginRenderFrame 入口");
        assertTrue(state.contains("public static void endRenderFrame()"), "endRenderFrame 入口");
        assertTrue(state.contains("public static void markProgrammaticFocus()"), "markProgrammaticFocus 入口");
        assertTrue(state.contains("public static boolean onHover("), "onHover 帧悬停状态机入口");
        int onHoverIdx = state.indexOf("public static boolean onHover(");
        int acknowledgeIdx = state.indexOf("public static boolean acknowledgeHover(", onHoverIdx);
        assertTrue(acknowledgeIdx > onHoverIdx, "onHover 必须先于 acknowledgeHover 定义");
        String onHoverBody = state.substring(onHoverIdx, acknowledgeIdx);
        assertFalse(onHoverBody.contains("tourActive"), "onHover 不再有巡览中不确认分支");
        assertTrue(onHoverBody.indexOf("hoveredThisFrame.add(cardId)") < onHoverBody.indexOf("if (captureInitialHoverThisFrame)"),
                "onHover 必须先记录本帧悬停，再判断程序定位帧抑制");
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

        // 有未看时每次重开都跳最新未看：current() 取 unseenHighlights 的第一张（最新未看），空则 null。
        assertTrue(state.contains("private static final Set<ResourceLocation> unseenHighlights = new LinkedHashSet<>();"),
                "unseenHighlights 必须是有序 LinkedHashSet（最新在前）");
        assertTrue(state.contains("private static final Set<ResourceLocation> pendingAcks = new LinkedHashSet<>();"),
                "Blocking #4：必须维护有序 pendingAcks 待确认过滤集合");
        assertTrue(state.contains("public static boolean isPendingAck("), "必须提供 isPendingAck 过滤判定");
        assertTrue(state.contains("public static List<ResourceLocation> withoutPendingAcks("),
                "必须提供 withoutPendingAcks 纯过滤方法供 HUD / 聚焦状态共用");
        assertTrue(state.contains("private static void settlePendingAcks("),
                "必须按服务端完整未读列表结算 pendingAcks（不在列表中的已落定确认需移除）");
        int currentIdx = state.indexOf("public static ResourceLocation current()");
        assertTrue(currentIdx > 0, "找不到 current()");
        String currentBody = state.substring(currentIdx, Math.min(state.length(), currentIdx + 220));
        assertTrue(currentBody.contains("unseenHighlights.isEmpty()"), "current() 以 unseenHighlights 是否为空判定 null");
        assertTrue(currentBody.contains("unseenHighlights.iterator().next()"),
                "current() 必须直接返回 unseenHighlights 中排在最前面的最新未看卡");
        assertFalse(currentBody.contains("cards."), "current() 不再依赖独立 cards 快照");

        // isActive() 对应 !unseenHighlights.isEmpty()：服务端未读清空后重开（unreadNewestFirst 为空），
        // 只要仍有旧未看卡就仍激活聚焦；全清完则不再跳转。
        int activeIdx = state.indexOf("public static boolean isActive()");
        assertTrue(activeIdx > 0, "找不到 isActive()");
        int cardsIdx = state.indexOf("public static List<ResourceLocation> cards()", activeIdx);
        assertTrue(cardsIdx > activeIdx, "找不到 cards()");
        String activeBody = state.substring(activeIdx, cardsIdx);
        assertTrue(activeBody.contains("!unseenHighlights.isEmpty()"), "isActive() 必须对应 !unseenHighlights.isEmpty()");

        // beginSession：把未读指南卡（最新在前）合并前插到旧 unseenHighlights 前面（去重，最新在前）。
        int beginIdx = state.indexOf("public static void beginSession(");
        int endSessionIdx = state.indexOf("public static void endSession()", beginIdx);
        assertTrue(beginIdx > 0 && endSessionIdx > beginIdx, "找不到 beginSession / endSession");
        String beginBody = state.substring(beginIdx, endSessionIdx);
        assertTrue(beginBody.contains("prependNewestFirst(unreadNewestFirst)"),
                "beginSession 必须把未读并入 unseenHighlights（最新在前）");
        assertTrue(beginBody.contains("resetHoverFrameState()"), "beginSession 必须重置跨帧悬停守卫");

        // mergeUnlocked（animateReplace=true 新解锁，含界面开着时）：前插新卡且不重置当前帧悬停守卫。
        int mergeIdx = state.indexOf("public static void mergeUnlocked(");
        int syncServerIdx = state.indexOf("public static void syncFromServer(", mergeIdx);
        assertTrue(mergeIdx > beginIdx && mergeIdx < endSessionIdx && syncServerIdx > mergeIdx,
                "必须提供 mergeUnlocked（新解锁合并）与 syncFromServer（权威水合）");
        String mergeBody = state.substring(mergeIdx, syncServerIdx);
        assertTrue(mergeBody.contains("settlePendingAcks("),
                "Blocking #4：mergeUnlocked 必须先用服务端完整列表结算 pendingAcks");
        assertTrue(mergeBody.contains("prependNewestFirst(unreadNewestFirst)"),
                "mergeUnlocked 必须把新解锁卡合并前插进 unseenHighlights（内部过滤 pendingAcks）");
        assertFalse(mergeBody.contains("resetHoverFrameState()"),
                "mergeUnlocked 不得重置当前帧悬停守卫（界面开着时新解锁不打断静止指针抑制）");

        // syncFromServer（animateReplace=false 登录/重生/换维度/撤销/确认回包）：替换水合；
        // R3 Blocking #1：仅清理已不在 unseenHighlights 里的保护项，保留仍未看卡片（静止指针下 B）的抑制状态。
        int prependIdx = state.indexOf("private static void prependNewestFirst(", syncServerIdx);
        assertTrue(prependIdx > syncServerIdx, "找不到 prependNewestFirst");
        String syncServerBody = state.substring(syncServerIdx, prependIdx);
        assertTrue(syncServerBody.contains("settlePendingAcks(fresh)"),
                "Blocking #4：syncFromServer 必须按服务端完整列表结算 pendingAcks");
        assertTrue(syncServerBody.contains("unseenHighlights.clear()"),
                "syncFromServer 必须替换旧 unseenHighlights（撤销的成就干净移除）");
        assertTrue(syncServerBody.contains("unseenHighlights.addAll(withoutPendingAcks(fresh))"),
                "syncFromServer 必须水合服务端权威未读列表（最新在前，过滤非指南与仍待确认卡片）");
        assertTrue(syncServerBody.contains("suppressedUntilLeave.retainAll(unseenHighlights)"),
                "Blocking #1：syncFromServer 只移除已不在未看集合里的 suppressedUntilLeave 保护项");
        assertFalse(syncServerBody.contains("resetHoverFrameState()"),
                "Blocking #1：syncFromServer 不得复位悬停帧守卫（否则延迟确认回包会清掉静止指针下未看卡的保护）");

        int callbackIdx = state.indexOf("public static void setAcknowledgeCallback(", prependIdx);
        assertTrue(callbackIdx > prependIdx, "找不到 prependNewestFirst 结尾 / setAcknowledgeCallback");
        String prependBody = state.substring(prependIdx, callbackIdx);
        assertTrue(prependBody.contains("List<ResourceLocation> fresh = normalize(unreadNewestFirst)"),
                "必须规范化传入的未读指南卡（最新在前）");
        assertTrue(prependBody.contains("new LinkedHashSet<>(fresh)"), "合并集合以传入卡开头（最新在前）");
        assertTrue(prependBody.indexOf("merged.addAll(unseenHighlights)") > prependBody.indexOf("new LinkedHashSet<>(fresh)"),
                "旧未看卡必须接在新卡之后，保持最新在前");
        assertTrue(prependBody.contains("unseenHighlights.addAll(merged)"), "合并结果必须写回 unseenHighlights（有序去重）");
        assertFalse(prependBody.contains("cards ="), "不再维护独立 cards 快照");
        assertFalse(state.contains("net.minecraft.client"), "聚焦状态保持纯 Java（无 Minecraft 客户端类型）");

        // 单卡悬停确认回调：无 MC 依赖 Consumer<ResourceLocation>，仅真实移除成功后才触发。
        assertTrue(state.contains("private static Consumer<ResourceLocation> acknowledgeCallback"),
                "单卡确认回调字段必须是无 MC 依赖的 Consumer<ResourceLocation>");
        assertTrue(state.contains("public static void setAcknowledgeCallback(@Nullable Consumer<ResourceLocation> callback)"),
                "必须提供 setAcknowledgeCallback 注入入口");
        int ackIdx = state.indexOf("public static boolean acknowledgeHover(");
        int awaitingIdx = state.indexOf("public static boolean isAwaitingHover(", ackIdx);
        assertTrue(ackIdx > 0 && awaitingIdx > ackIdx, "找不到 acknowledgeHover");
        String ackBody = state.substring(ackIdx, awaitingIdx);
        int removeIdx = ackBody.indexOf("unseenHighlights.remove(cardId)");
        int callbackAcceptIdx = ackBody.indexOf("acknowledgeCallback.accept(cardId)");
        assertTrue(removeIdx > 0, "悬停确认必须先尝试移除该卡");
        assertTrue(callbackAcceptIdx > removeIdx, "只有真正移除成功（返回 true）才触发单卡 ack 回调");
        assertTrue(ackBody.contains("if (!unseenHighlights.remove(cardId))"),
                "未真正移除时必须提前返回，不得误发单卡 ack");
        int pendingAddIdx = ackBody.indexOf("pendingAcks.add(cardId)");
        assertTrue(pendingAddIdx > removeIdx && pendingAddIdx < callbackAcceptIdx,
                "Blocking #4：悬停确认成功必须把 cardId 加入 pendingAcks 过滤集合（先于 ack 回调）");

        // endSession 只清瞬态守卫，不清 unseenHighlights（重开仍跳最新未看）；onLogout 才清空客户端内存。
        int logoutIdx = state.indexOf("public static void onLogout()");
        assertTrue(logoutIdx > endSessionIdx, "找不到 onLogout()");
        String endBody = state.substring(endSessionIdx, logoutIdx);
        assertFalse(endBody.contains("unseenHighlights.clear()"), "endSession 不能清空 unseenHighlights（重开仍跳最新未看）");
        int resetIdx = state.indexOf("private static void resetHoverFrameState()", logoutIdx);
        assertTrue(resetIdx > logoutIdx, "找不到 resetHoverFrameState()");
        String logoutBody = state.substring(logoutIdx, resetIdx);
        assertTrue(logoutBody.contains("unseenHighlights.clear()"), "onLogout 必须清空客户端内存 unseenHighlights");
        assertTrue(logoutBody.contains("pendingAcks.clear()"), "onLogout 必须清空 pendingAcks 待确认过滤集合");

        // 页签未读判定：isTabUnread / unseenCountInTab 基于 unseenHighlights 与 cardTabOf。
        int tabUnreadIdx = state.indexOf("public static boolean isTabUnread(");
        int tabCountIdx = state.indexOf("public static int unseenCountInTab(");
        assertTrue(tabUnreadIdx > 0 && tabCountIdx > tabUnreadIdx, "必须提供 isTabUnread 与 unseenCountInTab 纯方法");
        String isTabUnreadBody = state.substring(tabUnreadIdx, tabCountIdx);
        assertTrue(isTabUnreadBody.contains("unseenCountInTab(tabKey) > 0"),
                "isTabUnread 必须由 unseenCountInTab 派生");
        String unseenCountBody = state.substring(tabCountIdx);
        assertTrue(unseenCountBody.contains("GuideAdvancements.cardTabOf("),
                "页签未读计数必须按 GuideAdvancements.cardTabOf 归属页签");
        assertTrue(unseenCountBody.contains("unseenHighlights"),
                "页签未读计数必须基于 unseenHighlights（跨界面保留的唯一真源）");
        assertTrue(unseenCountBody.contains("tabKey.equals("), "按页签 key 精确匹配");
    }

    @Test
    void focusMathDropsTourBadgeAndProvidesTabMarkerGeometry() throws IOException {
        String math = stripComments(readSource(FOCUS_MATH));
        assertFalse(math.contains("TOUR_BADGE"), "巡览徽标常量必须移除");
        assertFalse(math.contains("BadgeLayout"), "巡览徽标布局必须移除");
        assertFalse(math.contains("tourBadgeLayout"), "tourBadgeLayout 必须移除");
        assertFalse(math.contains("currentHighlightAlpha"), "巡览当前卡 alpha 必须移除");
        assertTrue(math.contains("public static int awaitingHighlightAlpha(long nowMs)"), "保留 awaitingHighlightAlpha");
        assertTrue(math.contains("public static TabUnreadMarker tabUnreadMarker(int guiLeft, int guiTop, int index)"),
                "必须提供页签未读标记纯几何方法");
        assertTrue(math.contains("public record TabUnreadMarker("), "页签未读标记布局 record");
        assertFalse(math.contains("AdvancementTabType"), "纯数学类不得引用包私有枚举 AdvancementTabType");
        assertTrue(math.contains("TAB_ABOVE_WIDTH = 28") && math.contains("TAB_ABOVE_HEIGHT = 32")
                        && math.contains("TAB_ABOVE_STRIDE = 32") && math.contains("TAB_ABOVE_TOP = -28"),
                "ABOVE 页签外框几何（28×32，步进 32，窗口上方 28px）");
        assertTrue(math.contains("TAB_UNREAD_MARKER_FILL_RGB = 0xE8A828")
                        && math.contains("TAB_UNREAD_MARKER_HIGHLIGHT_RGB = 0xF6D77A")
                        && math.contains("TAB_UNREAD_MARKER_BORDER_RGB = 0x1B1208"),
                "页签未读标记配色与 GuideUnreadHud 琥珀金徽标统一");
    }

    @Test
    void widgetAndTabMixinsDrawHighlightsAndConfirmHover() throws IOException {
        String widget = stripComments(readSource(WIDGET_MIXIN));
        assertTrue(widget.contains("method = \"draw(Lnet/minecraft/client/gui/GuiGraphics;II)V\""),
                "高亮注入 AdvancementWidget.draw");
        assertTrue(widget.contains("at = @At(\"RETURN\")"), "高亮在 widget 绘制完成后叠加（同 pose / scissor 内）");
        assertTrue(widget.contains("Util.getMillis()"), "呼吸 alpha 必须随 Util.getMillis() 时间推进");
        assertTrue(widget.contains("GuideAdvancementFocusState.isAwaitingHover(cardId)"),
                "所有未读卡片统一按 isAwaitingHover 画等待悬停确认的醒目高亮环");
        assertTrue(widget.contains("GuideAdvancementFocusMath.awaitingHighlightAlpha(now)"), "等待悬停确认脉冲 alpha");
        assertTrue(widget.contains("dimblend$drawAwaitingFrame("), "保留 dimblend$drawAwaitingFrame 绘制");
        assertFalse(widget.contains("isTourActive"), "巡览状态（isTourActive）分支必须移除");
        assertFalse(widget.contains("isCurrent"), "巡览当前卡概念（isCurrent）必须移除");
        assertFalse(widget.contains("currentHighlightAlpha"), "巡览金框 alpha（currentHighlightAlpha）必须移除");
        assertFalse(widget.contains("dimblend$drawCurrentFrame"), "巡览当前卡金框绘制（drawCurrentFrame）必须移除");
        assertFalse(widget.contains("tourCard"), "tourCard 分支必须移除");
        assertFalse(widget.contains("otherHighlightAlpha"), "旧的弱高亮 otherHighlightAlpha 已移除");
        assertFalse(widget.contains("GuideAdvancementFocusState.isActive()"),
                "高亮不再只看会话是否活跃（跨界面关闭保留的待确认高亮也要画）");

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
        int hoverMethodEnd = widget.indexOf("private static void dimblend$drawAwaitingFrame(", hoverIdx);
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
        assertFalse(tab.contains("stopTour"), "自动巡览已移除：tab mixin 不再调用 stopTour");
        assertFalse(tab.contains("GuideAdvancementFocusState"), "tab mixin 不再依赖焦点会话状态");
    }

    @Test
    void hudHintRendersKeyAdvancementReachedPressKeyToViewInThreeLanguages() throws IOException {
        JsonObject zhCn = lang("zh_cn");
        JsonObject zhTw = lang("zh_tw");
        JsonObject enUs = lang("en_us");
        String beforeKey = "hud.dimblend_experience.guide_unread.hint_before";
        String afterKey = "hud.dimblend_experience.guide_unread.hint_after";
        // 决策 1：底行精确渲染为「关键进度已达成 按 [按键] 查看」。
        assertEquals("关键进度已达成 按 ", zhCn.get(beforeKey).getAsString(), "简中 hint_before");
        assertEquals(" 查看", zhCn.get(afterKey).getAsString(), "简中 hint_after");
        assertEquals("關鍵進度已達成 按 ", zhTw.get(beforeKey).getAsString(), "繁中 hint_before");
        assertEquals(" 查看", zhTw.get(afterKey).getAsString(), "繁中 hint_after");
        assertEquals("Key advancement! Press ", enUs.get(beforeKey).getAsString(), "英文 hint_before");
        assertEquals(" to view", enUs.get(afterKey).getAsString(), "英文 hint_after");

        String hud = stripComments(readSource(UNREAD_HUD));
        assertTrue(hud.contains("\"" + beforeKey + "\""), "GuideUnreadHud 必须引用前缀键 " + beforeKey);
        assertTrue(hud.contains("\"" + afterKey + "\""), "GuideUnreadHud 必须引用后缀键 " + afterKey);
        // 渲染顺序：hint_before -> 按键帽 -> hint_after；宽度取三行中最宽者，较长的 hint_before 自动撑宽卡片。
        assertTrue(hud.contains("font.width(hintBefore)"), "卡片宽度必须使用 hint_before 的实测像素宽度");
        assertTrue(hud.contains("cardWidthFor(font.width(tabName), font.width(title),"),
                "卡片宽度必须由 cardWidthFor 按三行最宽者计算（较长的 hint_before 自动撑宽卡片）");
        assertTrue(hud.contains("int keycapX = hintX + hintBeforeWidth;"),
                "按键帽必须紧跟在 hint_before 实测宽度之后，绝不重叠");
        assertTrue(hud.contains("graphics.drawString(font, hintAfter, keycapX + keycapWidth, hintTextY"),
                "hint_after 必须画在按键帽右侧之后");

        for (JsonObject lang : List.of(zhCn, zhTw, enUs)) {
            assertNull(lang.get("hud.dimblend_experience.advancement_tour.auto"),
                    "废弃的自动巡览徽标文案必须从三语删除");
            assertNull(lang.get("hud.dimblend_experience.advancement_tour.previous"), "旧「上一个」步进文案必须移除");
            assertNull(lang.get("hud.dimblend_experience.advancement_tour.next"), "旧「下一个」步进文案必须移除");
        }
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