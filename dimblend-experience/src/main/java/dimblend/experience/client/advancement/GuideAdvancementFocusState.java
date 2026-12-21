package dimblend.experience.client.advancement;

import dimblend.experience.advancement.GuideAdvancements;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * 打开成就界面时的「未读卡片导览」会话状态（纯静态、无 Minecraft 客户端类型，单测可覆盖）。
 *
 * <p>{@code GuideUnreadClient} 在 {@code AdvancementsScreen} 打开、{@code GuideUnreadHud} 清空未读之前
 * 调用 {@link #beginSession(List, long)} 快照本次要导览的未读卡片（最新在前）并记录起始时刻：</p>
 * <ul>
 *   <li><b>自动定时巡览</b>：{@code N >= 2} 时 {@code tourActive = true}，从第 0 张起每
 *       {@link #TOUR_DWELL_MS}（2.5 秒）由 {@link #tickTour(long)} 自动推进一张（返回新卡片 id，界面侧据此切页签、
 *       同步 {@code tabPage} 并居中）；最后一张停留满 2.5 秒后自动结束（{@code tourActive = false}，停在最后一张）。
 *       {@code N == 1} 不进入自动推进（首帧直接聚焦居中第 0 张）。</li>
 *   <li><b>用户交互立即停</b>：玩家手动点页签 / 拖动 / 滚轮时界面侧调用 {@link #stopTour()} 立刻结束自动推进；
 *       停掉巡览<b>不清除</b>任何高亮。</li>
 *   <li><b>播完后的悬停确认高亮（{@code unseenHighlights}）</b>：本会话的每张卡片都记入待确认集合，
 *       跨界面关闭保留（关闭界面后重开，未悬停确认的卡片仍高亮）；<b>只有</b>在自动巡览不进行时
 *       （播放完成或用户停掉巡览），鼠标真正悬停到卡片上由 {@link #onHover(ResourceLocation)}
 *       （按帧守卫后调 {@link #acknowledgeHover(ResourceLocation)}）把该卡移出集合（“看过了”），
 *       高亮随即消失。登出 {@link #onLogout()} 才整体清空集合。</li>
 *   <li><b>静止指针悬停守卫</b>：程序主动定位聚焦（单卡打开自动居中、自动巡览切卡/播完/停止）会把卡片
 *       居中到静止鼠标下方，因此每帧由界面 mixin 调 {@link #beginRenderFrame()} / {@link #endRenderFrame()}
 *       框定，并用 {@link #markProgrammaticFocus()} 标记定位帧：该帧落在卡片上的悬停、以及指针在离开前
 *       持续滞留在同一张卡上的悬停，都记入 {@code suppressedUntilLeave} 而不确认；必须等某一帧指针离开该卡
 *       后再次移入，才允许清除该卡高亮。指针原本不在任何卡上时不受影响，下一帧移入任意高亮卡立即确认。</li>
 * </ul>
 */
public final class GuideAdvancementFocusState {
    /** 自动巡览每张卡片停留时长（毫秒）。 */
    public static final long TOUR_DWELL_MS = 2500L;

    private static List<ResourceLocation> cards = List.of();
    private static int index;
    private static boolean tourActive;
    private static long cardShownAtMillis;

    /**
     * 待悬停确认高亮（“看过了”才消失）：跨界面关闭保留、仅在悬停确认或登出时移除。
     * 自动巡览进行中不接受悬停确认（防止静止的鼠标被自动居中到卡片下方而误清高亮）。
     */
    private static final Set<ResourceLocation> unseenHighlights = new LinkedHashSet<>();

    /**
     * 程序主动定位聚焦标记（单卡打开自动居中 / 自动巡览切卡、播完或停止）：置位后本帧落在卡片上的悬停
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
     * 开始一次导览会话：只保留指南卡片并去重（保持传入顺序：最新在前）；空/全非法列表 = 无会话。
     *
     * <p>本批卡片全部加入 {@link #unseenHighlights}（直到被悬停确认或登出）。{@code N >= 2} 启动自动巡览
     * （从下标 0 起计时 {@link #TOUR_DWELL_MS}）；{@code N == 1} 不进入自动巡览（卡片仍待悬停确认）。</p>
     */
    public static void beginSession(@Nullable List<ResourceLocation> unreadNewestFirst, long nowMillis) {
        cards = normalize(unreadNewestFirst);
        index = 0;
        cardShownAtMillis = nowMillis;
        tourActive = cards.size() >= 2;
        resetHoverFrameState();
        unseenHighlights.addAll(cards);
    }

    /**
     * 会话结束（界面关闭）：停止自动巡览并回到无会话状态。
     * <b>不清除</b> {@link #unseenHighlights}——玩家没来得及悬停确认的卡片在重开界面后仍保持高亮。
     */
    public static void endSession() {
        cards = List.of();
        index = 0;
        tourActive = false;
        cardShownAtMillis = 0L;
        resetHoverFrameState();
    }

    /** 登出 / 换角色：结束会话并清空全部待确认高亮（唯一清空 {@code unseenHighlights} 的入口）。 */
    public static void onLogout() {
        endSession();
        unseenHighlights.clear();
    }

    /** 清空跨帧瞬态悬停守卫状态（会话开始/结束/登出时调用，确保不残留旧帧状态）。 */
    private static void resetHoverFrameState() {
        captureInitialHoverThisFrame = false;
        hoveredThisFrame.clear();
        suppressedUntilLeave.clear();
    }

    /**
     * 立即停止自动巡览（用户手动点页签 / 拖动 / 滚轮）；<b>不清除</b> {@code unseenHighlights}。
     * 巡览从 active 变为 inactive 时按「程序主动定位」处理：同帧静止指针若停在卡片上不得误清高亮。
     */
    public static void stopTour() {
        if (tourActive) {
            tourActive = false;
            markProgrammaticFocus();
        }
    }

    /**
     * 界面 {@code mouseClicked} HEAD 的纯逻辑：任意鼠标按键（左 0 / 右 1 / 中 2）点击都必须停止自动巡览
     * （旧实现只在 {@code button == 0} 时取消，右键/中键仍会继续自动巡览）。停掉巡览会按任务要求
     * 标记程序主动定位，避免静止指针同帧误清高亮。
     *
     * @return 是否真的停止了正在进行的自动巡览
     */
    public static boolean stopTourOnMouseClick(int button) {
        if (!tourActive) {
            return false;
        }
        stopTour();
        return true;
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
     * 标记程序主动定位聚焦到某张卡（单卡打开自动居中、自动巡览切卡、播完或停止）：本帧落在卡片上的悬停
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

    /** 当前会话是否有卡片（界面侧决定是否继续定位 / 渲染巡览徽标）。 */
    public static boolean isActive() {
        return !cards.isEmpty();
    }

    /** 自动巡览是否正在推进（播放完成后或用户停掉巡览后为 false）。 */
    public static boolean isTourActive() {
        return tourActive;
    }

    /** 是否显示顶部右侧「自动巡览 x/N」只读徽标：自动推进中且卡片数 ≥ 2，播放结束后随之消失。 */
    public static boolean showTourBadge() {
        return tourActive && cards.size() >= 2;
    }

    /** 本次导览的卡片（不可变，最新在前）。 */
    public static List<ResourceLocation> cards() {
        return cards;
    }

    public static int count() {
        return cards.size();
    }

    /** 当前卡片的 0-based 下标；无会话时为 0。 */
    public static int index() {
        return index;
    }

    /** 巡览徽标显示用的 1-based 位置；无会话时为 0。 */
    public static int position() {
        return cards.isEmpty() ? 0 : index + 1;
    }

    @Nullable
    public static ResourceLocation current() {
        return cards.isEmpty() ? null : cards.get(index);
    }

    /** 该卡片是否属于本次导览会话。 */
    public static boolean contains(@Nullable ResourceLocation cardId) {
        return cardId != null && cards.contains(cardId);
    }

    /** 该卡片是否是自动巡览当前正在展示的卡片（明亮脉冲金框）。 */
    public static boolean isCurrent(@Nullable ResourceLocation cardId) {
        return tourActive && cardId != null && cardId.equals(current());
    }

    /**
     * 自动巡览计时（界面每帧 HEAD 调用）：
     * <ul>
     *   <li>未在巡览 / 无卡片 → {@code null}；</li>
     *   <li>距当前卡片展示未满 {@link #TOUR_DWELL_MS} → {@code null}；</li>
     *   <li>还有下一张 → 推进下标、重置计时起点，返回<b>新卡片 id</b>（界面侧据此切页签、同步 {@code tabPage} 并居中）；</li>
     *   <li>已在最后一张且停留满 → 播放完成：{@code tourActive = false}（停在最后一张，所有播过的卡片继续在
     *       {@code unseenHighlights} 里高亮等待悬停确认），返回 {@code null}。</li>
     * </ul>
     */
    @Nullable
    public static ResourceLocation tickTour(long nowMillis) {
        if (!tourActive || cards.isEmpty()) {
            return null;
        }
        if (nowMillis - cardShownAtMillis < TOUR_DWELL_MS) {
            return null;
        }
        if (index >= cards.size() - 1) {
            tourActive = false;
            cardShownAtMillis = nowMillis;
            // 播放完成（active -> inactive）：同帧静止指针若正停在最后一张卡上，按程序定位帧抑制误清。
            markProgrammaticFocus();
            return null;
        }
        index++;
        cardShownAtMillis = nowMillis;
        return cards.get(index);
    }

    /**
     * 本帧悬停回调（{@code AdvancementWidget.drawHover} HEAD，每帧只对鼠标真正落在其上的卡片调用）：
     * <ol>
     *   <li>先把卡片 id 记入 {@link #hoveredThisFrame}（{@link #endRenderFrame()} 据此判断指针是否已离开）；</li>
     *   <li>自动巡览进行中（{@code tourActive}）不接受确认；</li>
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
        if (tourActive) {
            return false;
        }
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
     * 悬停确认（“看过了”）：把该卡移出 {@link #unseenHighlights}，高亮随即消失。
     *
     * <p><b>自动巡览进行中（{@code tourActive}）不确认</b>：巡览会把卡片自动居中到静止鼠标下方，
     * 必须等播放完成或用户停掉巡览后才按真实悬停确认（与“播放完成后…鼠标悬停后结束”一致）。
     * 生产路径先经过 {@link #onHover(ResourceLocation)} 的按帧守卫；本方法保留为底层确认入口。</p>
     *
     * @return 该卡原先是否处于待确认高亮（本次是否真的把它移出了集合）
     */
    public static boolean acknowledgeHover(@Nullable ResourceLocation cardId) {
        if (tourActive || cardId == null) {
            return false;
        }
        return unseenHighlights.remove(cardId);
    }

    /** 该卡片是否仍在等待悬停确认（播过的卡片高亮环 / 角标）。 */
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
}