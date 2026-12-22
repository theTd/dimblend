package dimblend.experience.client.advancement;

import dimblend.experience.advancement.GuideAdvancements;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * 打开成就界面时的「未读指南卡」会话与高亮状态（纯静态、无 Minecraft 客户端类型，单测可覆盖）。
 *
 * <p>未读指南卡的唯一持久真源在服务端 {@code GuideUnreadAttachments.UNREAD}，客户端通过
 * {@code guide_unread_sync} 保持 {@link #unseenHighlights} 与之一致：</p>
 * <ul>
 *   <li><b>登录 / 重生 / 换维度 / 撤销的权威同步</b>（{@code animateReplace == false}）：{@link #syncFromServer(List)}
 *       用服务端未读列表（最新在前）<b>替换</b> {@link #unseenHighlights}。重连后所有未悬停确认的卡自动恢复
 *       卡片高亮、页签标记与打开自动跳转；被撤销的成就也会干净移除。</li>
 *   <li><b>新解锁同步</b>（{@code animateReplace == true}）：{@link #mergeUnlocked(List)} 把新解锁的卡
 *       （最新在前）合并前插进 {@link #unseenHighlights}，即使成就界面正开着也能立刻出现高亮与页签标记。
 *       合并前会先剔除仍在 {@link #pendingAcks} 中等待服务端落定确认的旧卡（Blocking #4）：服务端尚未处理
 *       某张旧卡的 ack 时发来的过期新解锁列表可能仍包含该卡，绝不能让它复活。</li>
 *   <li><b>待确认过滤集合（{@code pendingAcks}）</b>：玩家悬停真正确认某张卡时加入；收到 S2C 权威同步
 *       （{@code animateReplace == false}）或完整新解锁列表时，若其中已不含该卡说明服务端已落定确认，从
 *       {@link #pendingAcks} 移除。所有同步路径（{@link #mergeUnlocked(List)} / {@link #syncFromServer(List)} /
 *       {@link #beginSession(List)}）在写入 {@link #unseenHighlights} 前都会过滤掉仍在 {@link #pendingAcks}
 *       中的卡片；登出 {@link #onLogout()} 清空该集合。</li>
 *   <li><b>打开界面</b>：{@code GuideUnreadClient} 在 {@code AdvancementsScreen} 打开时调用
 *       {@link #beginSession(List)} 把 HUD 里的未读列表（最新在前）并入 {@link #unseenHighlights}
 *       （去重，最新在前；不发送任何服务端清除包）。{@link #current()} 直接返回
 *       {@link #unseenHighlights} 中排在最前面的卡片（最新未看），为空则 {@code null}。界面首帧 / 迟到
 *       widget 重试都只定向选中并居中这一张，没有定时自动轮播 / 推进状态；玩家没确认直接关界面，下次重开
 *       仍会跳回当前最新的未看卡。</li>
 *   <li><b>待悬停确认高亮（{@code unseenHighlights}）</b>：鼠标真正悬停到卡片上由
 *       {@link #onHover(ResourceLocation)}（按帧守卫后调 {@link #acknowledgeHover(ResourceLocation)}）
 *       把该卡移出集合（“看过了”），高亮随即消失，集合里的下一张最新未看卡自然成为 {@link #current()}。
 *       真正移除成功时通过 {@link #setAcknowledgeCallback(Consumer)} 注册的回调通知客户端胶水层
 *       （发包让服务端只移除这一张卡并同步清 HUD）。页签未读判定
 *       {@link #isTabUnread(String)} / {@link #unseenCountInTab(String)} 直接由该集合派生。
 *       登出 {@link #onLogout()} 清空客户端内存状态，重连后由服务端登录同步重新水合。</li>
 *   <li><b>静止指针悬停守卫</b>：程序主动定位聚焦（打开自动居中到最新未看卡）会把卡片居中到静止鼠标下方，
 *       因此每帧由界面 mixin 调 {@link #beginRenderFrame()} / {@link #endRenderFrame()} 框定，并用
 *       {@link #markProgrammaticFocus()} 标记定位帧：该帧落在卡片上的悬停、以及指针在离开前持续滞留在同一张
 *       卡上的悬停，都记入 {@code suppressedUntilLeave} 而不确认；必须等某一帧指针离开该卡后再次移入，才允许
 *       清除该卡高亮。指针原本不在任何卡上时不受影响，下一帧移入任意高亮卡立即确认。权威同步
 *       （{@link #syncFromServer(List)}）只清理已不在 {@link #unseenHighlights} 里的保护项
 *       （{@code suppressedUntilLeave.retainAll(unseenHighlights)}），不会清空仍未看卡片的抑制状态与
 *       当前定位帧捕获标记——否则延迟抵达的单卡确认回包会让静止指针下的下一张未看卡被下一帧误确认
 *       （R3 Blocking #1）。</li>
 * </ul>
 */
public final class GuideAdvancementFocusState {

    /**
     * 待悬停确认高亮（“看过了”才消失）：有序（最新在前）、跨界面关闭保留、在悬停确认或权威同步时移除。
     * 同时是 {@link #current()} 聚焦目标与第一页页签未读标记（{@link #isTabUnread(String)}）的唯一数据源。
     */
    private static final Set<ResourceLocation> unseenHighlights = new LinkedHashSet<>();

    /**
     * 已悬停确认、但服务端尚未落定确认（还没收到不含该卡的权威同步）的卡片 id（Blocking #4）。
     * 过期的新解锁同步可能仍带着这些旧卡；同步与 HUD 更新前一律过滤，收到服务端不再包含该卡的完整
     * 未读列表后从本集合移除，登出时清空。
     */
    private static final Set<ResourceLocation> pendingAcks = new LinkedHashSet<>();

    /** 单卡悬停确认成功后的客户端回调（由 GuideUnreadClient 注册发单卡 ack 包 + 清 HUD）；单测可静默/替换。 */
    private static Consumer<ResourceLocation> acknowledgeCallback = cardId -> {
    };

    /**
     * 程序主动定位聚焦标记（打开自动居中到最新未看卡 / 迟到 widget 重试成功）：置位后本帧落在卡片上的悬停
     * 一律视为静止指针误触，加入 {@link #suppressedUntilLeave} 等待下一次真正移入；每帧
     * {@link #endRenderFrame()} 结算后复位（帧间树更新触发的定位也会保留到下一帧结算）。
     */
    private static boolean captureInitialHoverThisFrame;

    /** 本帧 {@code drawHover} 回调报告悬停到的卡片 id（每帧 {@link #beginRenderFrame()} 清空）。 */
    private static final Set<ResourceLocation> hoveredThisFrame = new LinkedHashSet<>();

    /**
     * 已被程序定位「压在静止指针下方」的卡片：指针在某一帧不再悬停于该卡之前，都不得确认清除高亮。
     * 每帧 {@link #endRenderFrame()} 移除本帧未出现在 {@link #hoveredThisFrame} 里的 id（指针已离开）。
     */
    private static final Set<ResourceLocation> suppressedUntilLeave = new LinkedHashSet<>();

    private GuideAdvancementFocusState() {
    }

    /**
     * 开始一次会话：把本次未读的指南卡片（{@code unreadNewestFirst}，过滤非指南条目并去重）插在先前
     * 尚未悬停确认的旧 {@link #unseenHighlights} <b>前面</b>（去重，仍保持最新在前）；传入空/全非法列表时
     * 只保留旧未看卡。并入后的集合即是 {@link #current()} 的取值来源：排在最前面的就是最新未看卡。
     */
    public static void beginSession(@Nullable List<ResourceLocation> unreadNewestFirst) {
        prependNewestFirst(unreadNewestFirst);
        resetHoverFrameState();
    }

    /**
     * 成就界面正开着时收到新解锁同步（{@code animateReplace == true}）：把新解锁的指南卡（最新在前）
     * 合并前插进 {@link #unseenHighlights}，让新卡立刻出现卡片高亮与对应页签未读标记。
     * 不重置帧悬停守卫（不触碰 {@link #suppressedUntilLeave} / {@link #captureInitialHoverThisFrame} /
     * {@link #hoveredThisFrame}，不打断当前帧的静止指针抑制状态；合并只增删过滤不存在的旧卡）。
     */
    public static void mergeUnlocked(@Nullable List<ResourceLocation> unreadNewestFirst) {
        settlePendingAcks(normalize(unreadNewestFirst));
        prependNewestFirst(unreadNewestFirst);
    }

    /**
     * 服务端权威未读同步（登录 / 重生 / 换维度 / 撤销 / 单卡确认回包，{@code animateReplace == false}）：
     * 用服务端未读列表（最新在前，过滤非指南条目并去重）<b>替换</b> {@link #unseenHighlights}。
     * 重连后所有未悬停确认的卡恢复高亮、页签标记与打开自动跳转；被撤销的成就干净移除。
     * 先按服务端完整列表结算 {@link #pendingAcks}（列表里已没有的待确认卡说明服务端已落定），
     * 再过滤仍待确认的卡片，避免权威同步把刚确认但服务端尚未处理的旧卡复活。
     *
     * <p><b>不重置静止指针悬停守卫</b>（R3 Blocking #1）：仅把已不在 {@link #unseenHighlights} 里的
     * {@link #suppressedUntilLeave} 保护项移除，保留仍未看卡片（例如关闭重开后刚被自动定位居中到静止
     * 指针下的 B）的抑制状态与当前定位帧捕获标记 {@link #captureInitialHoverThisFrame}。否则先前确认
     * A 的延迟回包抵达后，下一帧无需移动鼠标就会误确认仍压在指针下的 B。</p>
     */
    public static void syncFromServer(@Nullable List<ResourceLocation> unreadNewestFirst) {
        List<ResourceLocation> fresh = normalize(unreadNewestFirst);
        settlePendingAcks(fresh);
        unseenHighlights.clear();
        unseenHighlights.addAll(withoutPendingAcks(fresh));
        suppressedUntilLeave.retainAll(unseenHighlights);
    }

    /** 把指南卡片（最新在前）合并前插进 unseenHighlights 前面（去重，保持最新在前）。 */
    private static void prependNewestFirst(@Nullable List<ResourceLocation> unreadNewestFirst) {
        List<ResourceLocation> fresh = normalize(unreadNewestFirst);
        fresh = withoutPendingAcks(fresh);
        LinkedHashSet<ResourceLocation> merged = new LinkedHashSet<>(fresh);
        merged.addAll(unseenHighlights);
        unseenHighlights.clear();
        unseenHighlights.addAll(merged);
    }

    /**
     * 注册单卡悬停确认成功后的客户端回调（无 Minecraft 依赖，单测可替换/传 {@code null} 复位为静默）。
     * 生产路径由 {@code GuideUnreadClient} 注册：发 {@code AcknowledgeGuideUnreadPayload(cardId)} 并清 HUD 残留。
     */
    public static void setAcknowledgeCallback(@Nullable Consumer<ResourceLocation> callback) {
        acknowledgeCallback = callback == null ? cardId -> {
        } : callback;
    }

    /**
     * 会话结束（界面关闭）：只清跨帧瞬态悬停守卫状态。
     * <b>不清除</b> {@link #unseenHighlights}——玩家没来得及悬停确认的卡片在重开界面后仍是聚焦目标
     * （{@link #current()} 返回其中最新的未看卡），高亮与所在页签的未读标记也继续保留。
     */
    public static void endSession() {
        resetHoverFrameState();
    }

    /** 登出 / 换角色：结束会话并清空客户端内存里的全部待确认高亮与待确认过滤集合（重连后由服务端同步重新水合）。 */
    public static void onLogout() {
        endSession();
        unseenHighlights.clear();
        pendingAcks.clear();
    }

    /** 清空跨帧瞬态悬停守卫状态（会话开始/结束/登出时调用，确保不残留旧帧状态）。 */
    private static void resetHoverFrameState() {
        captureInitialHoverThisFrame = false;
        hoveredThisFrame.clear();
        suppressedUntilLeave.clear();
    }

    /** render HEAD：开始一帧悬停记录（不清 {@link #captureInitialHoverThisFrame}：帧间定位标记要保留到本帧结算）。 */
    public static void beginRenderFrame() {
        hoveredThisFrame.clear();
    }

    /**
     * render TAIL：结算本帧悬停。清除一次性定位捕获标记，并把本帧未出现在 {@link #hoveredThisFrame} 里的
     * {@link #suppressedUntilLeave} 卡片移除（意味着指针已离开该卡，下次重新移入即可确认并只清除该卡）。
     */
    public static void endRenderFrame() {
        captureInitialHoverThisFrame = false;
        suppressedUntilLeave.retainAll(hoveredThisFrame);
    }

    /**
     * 标记程序主动定位聚焦到某张卡（打开自动居中到最新未看卡、迟到 widget 重试成功）：本帧落在卡片上的悬停
     * 加入 {@link #suppressedUntilLeave}，不当作真实悬停确认。
     */
    public static void markProgrammaticFocus() {
        captureInitialHoverThisFrame = true;
    }

    /** 过滤出指南卡片并去重，保持输入顺序；返回不可变列表。 */
    public static List<ResourceLocation> normalize(@Nullable List<ResourceLocation> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<ResourceLocation> unique = new LinkedHashSet<>();
        for (ResourceLocation id : ids) {
            if (id != null && GuideAdvancements.isGuideCard(id)) {
                unique.add(id);
            }
        }
        return unique.isEmpty() ? List.of() : Collections.unmodifiableList(new ArrayList<>(unique));
    }

    /** 当前是否还有未看指南卡（界面侧据此决定是否继续定位聚焦）。 */
    public static boolean isActive() {
        return !unseenHighlights.isEmpty();
    }

    /** 当前全部未看指南卡（不可变只读快照，最新在前）。 */
    public static List<ResourceLocation> cards() {
        return unseenHighlights.isEmpty()
                ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(unseenHighlights));
    }

    /** 当前未看指南卡数量。 */
    public static int count() {
        return unseenHighlights.size();
    }

    /** 本次会话要定位的卡片：当前 {@link #unseenHighlights} 里排在最前面的（最新未看）；为空时 {@code null}。 */
    @Nullable
    public static ResourceLocation current() {
        return unseenHighlights.isEmpty() ? null : unseenHighlights.iterator().next();
    }

    /** 该卡片当前是否仍在未看集合中（待悬停确认）。 */
    public static boolean contains(@Nullable ResourceLocation cardId) {
        return cardId != null && unseenHighlights.contains(cardId);
    }

    /**
     * 本帧悬停回调（{@code AdvancementWidget.drawHover} HEAD，每帧只对鼠标真正落在其上的卡片调用）：
     * <ol>
     *   <li>先把卡片 id 记入 {@link #hoveredThisFrame}（{@link #endRenderFrame()} 据此判断指针是否已离开）；</li>
     *   <li>本帧是程序主动定位聚焦帧（{@link #captureInitialHoverThisFrame}）→ 记入
     *       {@link #suppressedUntilLeave}，本帧不清除；</li>
     *   <li>该卡仍在 {@link #suppressedUntilLeave}（指针从定位帧起就没离开过）→ 继续等待，不清除；</li>
     *   <li>否则按真实悬停确认，只清除该卡自己的待确认高亮。</li>
     * </ol>
     *
     * @return 该卡原先是否处于待确认高亮（本次是否真的清除了高亮）
     */
    public static boolean onHover(@Nullable ResourceLocation cardId) {
        if (cardId == null) {
            return false;
        }
        hoveredThisFrame.add(cardId);
        if (captureInitialHoverThisFrame) {
            suppressedUntilLeave.add(cardId);
            return false;
        }
        if (suppressedUntilLeave.contains(cardId)) {
            return false;
        }
        return acknowledgeHover(cardId);
    }

    /**
     * 悬停确认（“看过了”）：把该卡移出 {@link #unseenHighlights}，高亮与所在页签的未读标记随即按数据源更新
     * （某页签最后一张卡被确认后该页签 {@link #isTabUnread(String)} 自动变 {@code false}）。
     * 真正移除成功时触发 {@link #setAcknowledgeCallback(Consumer)} 注册的回调，通知服务端持久化移除该卡。
     * 生产路径先经过 {@link #onHover(ResourceLocation)} 的按帧守卫；本方法保留为底层确认入口。
     *
     * @return 该卡原先是否处于待确认高亮（本次是否真的把它移出了集合）
     */
    public static boolean acknowledgeHover(@Nullable ResourceLocation cardId) {
        if (cardId == null) {
            return false;
        }
        if (!unseenHighlights.remove(cardId)) {
            return false;
        }
        pendingAcks.add(cardId);
        acknowledgeCallback.accept(cardId);
        return true;
    }

    /** 该卡片是否仍在等待悬停确认（高亮环 / 角标）。 */
    public static boolean isAwaitingHover(@Nullable ResourceLocation cardId) {
        return cardId != null && unseenHighlights.contains(cardId);
    }

    /** 当前全部待悬停确认的卡片（只读快照，诊断 / 单测用）。 */
    public static Set<ResourceLocation> unseenHighlights() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(unseenHighlights));
    }

    /** 待悬停确认的卡片数量。 */
    public static int unseenHighlightCount() {
        return unseenHighlights.size();
    }

    /** 该卡片是否已悬停确认、但服务端尚未通过权威同步落定该确认（待确认过滤集合成员）。 */
    public static boolean isPendingAck(@Nullable ResourceLocation cardId) {
        return cardId != null && pendingAcks.contains(cardId);
    }

    /** 当前等待服务端落定确认的卡片 id（只读快照，诊断 / 单测用）。 */
    public static Set<ResourceLocation> pendingAcks() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(pendingAcks));
    }

    /**
     * 过滤掉仍在 {@link #pendingAcks} 中等待服务端落定确认的卡片，保持输入顺序；null / 空返回不可变空列表。
     * 供 S2C 同步（聚焦状态与 HUD 状态机）共同使用，防止过期新解锁列表把刚确认的旧卡复活。
     */
    public static List<ResourceLocation> withoutPendingAcks(@Nullable List<ResourceLocation> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        if (pendingAcks.isEmpty()) {
            return Collections.unmodifiableList(new ArrayList<>(ids));
        }
        List<ResourceLocation> filtered = new ArrayList<>(ids.size());
        for (ResourceLocation id : ids) {
            if (id != null && !pendingAcks.contains(id)) {
                filtered.add(id);
            }
        }
        return filtered.isEmpty() ? List.of() : Collections.unmodifiableList(filtered);
    }

    /**
     * 服务端同步的是完整未读列表：若某张 pendingAcks 卡片已不在列表中，说明服务端已落定确认该卡，
     * 从待确认集合中移除。仍在新解锁列表里的卡片继续保留过滤（服务端尚未处理其 ack）。
     */
    private static void settlePendingAcks(List<ResourceLocation> authoritativeNewestFirst) {
        if (!pendingAcks.isEmpty()) {
            pendingAcks.retainAll(authoritativeNewestFirst);
        }
    }

    /**
     * 该指南页签是否还有未读（待悬停确认）的卡片——第一页页签未读标记的判定。
     *
     * @param tabKey 指南页签名（{@code survival / regions / train / power / threats}）；未知或 {@code null} 返回 false
     */
    public static boolean isTabUnread(@Nullable String tabKey) {
        return unseenCountInTab(tabKey) > 0;
    }

    /**
     * 该指南页签内尚未悬停确认的卡片数量（基于 {@link #unseenHighlights} 与
     * {@link GuideAdvancements#cardTabOf(ResourceLocation)} 派生）。
     *
     * @param tabKey 指南页签名；未知、非指南页签或 {@code null} 返回 0
     */
    public static int unseenCountInTab(@Nullable String tabKey) {
        if (tabKey == null) {
            return 0;
        }
        int count = 0;
        for (ResourceLocation cardId : unseenHighlights) {
            if (tabKey.equals(GuideAdvancements.cardTabOf(cardId))) {
                count++;
            }
        }
        return count;
    }
}