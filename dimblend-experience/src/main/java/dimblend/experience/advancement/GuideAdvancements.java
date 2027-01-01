package dimblend.experience.advancement;

import dimblend.experience.advancement.guide.GuideAdvancementData;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * 5 个 Excel 指南成就页签的公共数据/服务端授予入口。
 *
 * <p>根节点与卡片都在 {@code dimblend_experience:guide/<tab>/...} 下；本类只碰数据与
 * {@link ServerPlayer}，不引用任何客户端类型。结构化网格坐标见 {@link GuideAdvancementData}。</p>
 */
public final class GuideAdvancements {
    public static final String MOD_ID = "dimblend_experience";
    public static final String GUIDE_PREFIX = "guide/";
    public static final ResourceLocation TRAIN_ROOT = id("guide/train/root");
    public static final ResourceLocation END_ENDER_BRAKE = id("guide/threats/end_ender_brake");

    private GuideAdvancements() {
    }

    public static boolean isDragonBreathGated(@Nullable ResourceLocation id) {
        return id != null && GuideAdvancementData.DRAGON_BREATH_GATED_CARDS.contains(id);
    }

    /** 权威 {@code PlayerAdvancements#award} 门控判据：「威胁-龙息」未达成前严禁授予第 7 行四张列车卡的任意判据。 */
    public static boolean shouldBlockDirectAward(@Nullable ResourceLocation id, boolean dragonBreathDone) {
        return !dragonBreathDone && isDragonBreathGated(id);
    }

    public static boolean isHiddenUntilDone(@Nullable ResourceLocation id) {
        return id != null && GuideAdvancementData.HIDDEN_UNTIL_DONE_CARDS.contains(id);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    public static List<ResourceLocation> tabRoots() {
        return GuideAdvancementData.TAB_ROOTS;
    }

    public static boolean isGuideRoot(@Nullable ResourceLocation id) {
        return id != null && GuideAdvancementData.TAB_ROOTS.contains(id);
    }

    public static boolean isGuideRoot(@Nullable AdvancementNode node) {
        return node != null && isGuideRoot(node.holder().id());
    }

    /** 第 1 页 5 个 Excel 指引页签的 183 张卡片（不含 5 个根节点，也不含第 2/3 页 DBL 成就）。 */
    public static boolean isGuideCard(@Nullable ResourceLocation id) {
        return id != null
                && MOD_ID.equals(id.getNamespace())
                && id.getPath().startsWith(GUIDE_PREFIX)
                && !id.getPath().endsWith("/root");
    }

    public static boolean isGuideCard(@Nullable AdvancementHolder holder) {
        return holder != null && isGuideCard(holder.id());
    }

    /** 卡片所属页签名（survival/regions/train/power/threats）；非指南卡片返回 null。 */
    @Nullable
    public static String cardTabOf(@Nullable ResourceLocation cardId) {
        if (!isGuideCard(cardId)) {
            return null;
        }
        String path = cardId.getPath();
        int slash = path.indexOf('/', GUIDE_PREFIX.length());
        if (slash < 0) {
            return null;
        }
        return path.substring(GUIDE_PREFIX.length(), slash);
    }

    /** 节点属于任一指南页签（根或卡片）。 */
    public static boolean isInGuideTab(@Nullable AdvancementNode node) {
        if (node == null) {
            return false;
        }
        ResourceLocation rootId = node.root().holder().id();
        return MOD_ID.equals(rootId.getNamespace()) && rootId.getPath().startsWith(GUIDE_PREFIX);
    }

    /** 节点属于任意 DBL 或指南自定义页签（二者都用扁平网格、隐藏根图标）。 */
    public static boolean isCustomTab(@Nullable AdvancementNode node) {
        return DblAdvancements.isInTab(node) || isInGuideTab(node);
    }

    /** {@code AdvancementWidget.drawConnectivity} 的分流结果（纯函数，单测可直接断言）。 */
    public enum ConnectivityRule {
        /** DBL 散点页签：整棵树完全不画连线。 */
        HIDE_ALL,
        /** 指南页签第一列卡片：隐藏「隐藏根 → 卡片」这一段，但仍要递归画卡片子树的连线。 */
        HIDE_ROOT_LINK_RECURSE,
        /** 其它所有情况：原版 drawConnectivity 照常画。 */
        VANILLA
    }

    /**
     * 连线分流规则：DBL 散点页签保持无连线；指南页签里只有直连隐藏根（{@code guide/*\/root}）
     * 的第一列卡片隐藏 root→卡片 那一段，其余父→子连线（含 regions 第二行分支的 L 形折线）全部交还原版。
     */
    public static ConnectivityRule connectivityRule(boolean dblTab, boolean guideTab, boolean parentIsGuideRoot) {
        if (dblTab) {
            return ConnectivityRule.HIDE_ALL;
        }
        if (guideTab && parentIsGuideRoot) {
            return ConnectivityRule.HIDE_ROOT_LINK_RECURSE;
        }
        return ConnectivityRule.VANILLA;
    }

    /** 指南页签的页名（survival/regions/train/power/threats），非指南根返回 null。 */
    @Nullable
    public static String tabOf(ResourceLocation rootId) {
        if (!isGuideRoot(rootId)) {
            return null;
        }
        String path = rootId.getPath();
        int slash = path.indexOf('/', GUIDE_PREFIX.length());
        return slash < 0 ? path.substring(GUIDE_PREFIX.length()) : path.substring(GUIDE_PREFIX.length(), slash);
    }

    public static void centerRoot(AdvancementNode root) {
        setLocation(root, 0.0F, 0.0F);
    }

    public static void placeNode(AdvancementNode node) {
        GuideAdvancementData.GridPos pos = GuideAdvancementData.GRID.get(node.holder().id());
        if (pos != null) {
            setLocation(node, pos.x(), pos.y());
        }
    }

    private static void setLocation(AdvancementNode node, float x, float y) {
        DisplayInfo display = node.advancement().display().orElse(null);
        if (display != null) {
            display.setLocation(x, y);
        }
    }

    public static boolean isPending(@Nullable ServerPlayer player, @Nullable ResourceLocation advancementId) {
        if (player == null || !player.isAlive() || player.isSpectator() || advancementId == null) {
            return false;
        }
        if (isDragonBreathGated(advancementId) && !isDone(player, END_ENDER_BRAKE)) {
            return false;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(advancementId);
        return holder != null && !player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    public static boolean isDone(@Nullable ServerPlayer player, @Nullable ResourceLocation advancementId) {
        if (player == null || advancementId == null) {
            return false;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(advancementId);
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    /** 授予一张卡片：把该卡片 JSON 里的所有必需判据全部点亮，然后尝试行组长卡汇总。 */
    public static boolean grant(@Nullable ServerPlayer player, @Nullable ResourceLocation cardId) {
        if (player == null || !player.isAlive() || player.isSpectator() || cardId == null) {
            return false;
        }
        if (isDragonBreathGated(cardId) && !isDone(player, END_ENDER_BRAKE)) {
            return false;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(cardId);
        if (holder == null) {
            return false;
        }
        if (player.getAdvancements().getOrStartProgress(holder).isDone()) {
            return false;
        }
        boolean changed = false;
        for (String criterion : holder.value().criteria().keySet()) {
            if (player.getAdvancements().award(holder, criterion)) {
                changed = true;
            }
        }
        if (changed) {
            checkThreatRollup(player, cardId);
        }
        return changed;
    }

    /** 只点亮一个判据（例如 multi-criterion 的「打破甘蔗」）。 */
    public static boolean awardCriterion(@Nullable ServerPlayer player, @Nullable ResourceLocation cardId,
                                         @Nullable String criterion) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || cardId == null || criterion == null) {
            return false;
        }
        if (isDragonBreathGated(cardId) && !isDone(player, END_ENDER_BRAKE)) {
            return false;
        }
        AdvancementHolder holder = player.server.getAdvancements().get(cardId);
        if (holder == null || player.getAdvancements().getOrStartProgress(holder).isDone()) {
            return false;
        }
        boolean awarded = player.getAdvancements().award(holder, criterion);
        if (awarded && player.getAdvancements().getOrStartProgress(holder).isDone()) {
            checkThreatRollup(player, cardId);
        }
        return awarded;
    }

    /** 任意威胁行成员完成后：若同一行成员全完成，则立刻授予该行组长（完成所有后续成就）。 */
    public static void checkThreatRollup(@Nullable ServerPlayer player, @Nullable ResourceLocation memberId) {
        if (player == null || memberId == null) {
            return;
        }
        for (Map.Entry<ResourceLocation, List<ResourceLocation>> entry : GuideAdvancementData.THREAT_ROLLUP.entrySet()) {
            if (!entry.getValue().contains(memberId)) {
                continue;
            }
            if (!isPending(player, entry.getKey())) {
                return;
            }
            for (ResourceLocation member : entry.getValue()) {
                if (!isDone(player, member)) {
                    return;
                }
            }
            grant(player, entry.getKey());
            return;
        }
    }

    /** 威胁行组长对应的成员列表（测试/服务端用）。 */
    public static Map<ResourceLocation, List<ResourceLocation>> threatRollup() {
        return GuideAdvancementData.THREAT_ROLLUP;
    }
}
