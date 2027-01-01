package dimblend.blocks.compat.rail;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * 列车加压管道集中温控的纯数值与分配规则（独立单测覆盖，不碰世界或三方类）。
 */
public final class TrainTubeHvacRules {

    /** 每台高压水泵提供 1 个出风口配额所需的最低转速（RPM）。 */
    public static final float RPM_PER_VENT = 64.0f;

    /** 单台高压水泵最高可提供的出风口配额（256 RPM → 4 个）。 */
    public static final int MAX_VENTS_PER_PUMP = 4;

    /**
     * 决策页 Q6 开关 1：是否允许在加压管道后继续延伸多节烟囱（含弯头），以每个敞开端作为出风口。
     * 改为 {@code false} 时仅直接紧贴加压管道的烟囱可作为出风口。
     */
    public static volatile boolean ALLOW_SMOKESTACK_CHAINS = true;

    /**
     * 决策页 Q6 开关 2：液体管网被强制推入热气/冷气时是否对称爆管。
     * {@code true}（默认）= 对称爆管；{@code false} = 清空存液并切为气体模式不爆管。
     */
    public static volatile boolean SYMMETRIC_LIQUID_GAS_EXPLODE = true;

    private TrainTubeHvacRules() {
    }

    /** 候选出风口（含到最近有效泵入口的管道跳数距离）。 */
    public record CandidateVent(BlockPos smokestackPos, Direction outletFace, BlockPos airPos, int distance) {
        public CandidateVent {
            smokestackPos = smokestackPos.immutable();
            airPos = airPos.immutable();
        }
    }

    private static final Comparator<CandidateVent> NEAREST_FIRST = Comparator
            .comparingInt(CandidateVent::distance)
            .thenComparingLong(v -> v.smokestackPos().asLong())
            .thenComparingInt(v -> v.outletFace().ordinal());

    /**
     * 单台高压水泵按绝对转速折算的出风口配额：
     * {@code <64 → 0}，{@code 64..127 → 1}，{@code 128..191 → 2}，{@code 192..255 → 3}，{@code >=256 → 4}。
     */
    public static int ventQuotaForRpm(float absRpm) {
        if (Float.isNaN(absRpm) || absRpm < RPM_PER_VENT) {
            return 0;
        }
        return Math.min(MAX_VENTS_PER_PUMP, (int) Math.floor(absRpm / RPM_PER_VENT));
    }

    /**
     * 合并同一条加压管道分量上所有有效热/冷气输入配额：
     * 同时有热气与冷气输入 → {@link TrainTubeClimateMode#NEUTRALIZED}（中和、不出风、不炸管）。
     */
    public static TrainTubeClimateMode combineInputs(int hotQuota, int coldQuota) {
        boolean hasHot = hotQuota > 0;
        boolean hasCold = coldQuota > 0;
        if (hasHot && hasCold) {
            return TrainTubeClimateMode.NEUTRALIZED;
        }
        if (hasHot) {
            return TrainTubeClimateMode.HOT;
        }
        if (hasCold) {
            return TrainTubeClimateMode.COLD;
        }
        return TrainTubeClimateMode.NONE;
    }

    /** 当前气体状态下，如果外部强制向管内注入液体，是否应当炸管。 */
    public static boolean shouldExplodeOnLiquidIntoGas(TrainTubeClimateMode mode) {
        return mode != null && mode.carriesGas();
    }

    /** 当前管内已有液体（poolAmount > 0）且来了气体输入时，是否应当炸管。 */
    public static boolean shouldExplodeOnGasIntoLiquid(int existingPoolMb, TrainTubeClimateMode incomingMode) {
        return SYMMETRIC_LIQUID_GAS_EXPLODE
                && existingPoolMb > 0
                && incomingMode != null
                && incomingMode.carriesGas();
    }

    /**
     * 按距最近有效泵入口的管道距离从小到大去重并保留全部候选出风口。
     */
    public static List<CandidateVent> deduplicateVents(List<CandidateVent> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Map<String, CandidateVent> bestByOutlet = new LinkedHashMap<>();
        for (CandidateVent candidate : candidates) {
            String key = candidate.smokestackPos().asLong() + ":" + candidate.outletFace().ordinal();
            CandidateVent prev = bestByOutlet.get(key);
            if (prev == null || candidate.distance() < prev.distance()) {
                bestByOutlet.put(key, candidate);
            }
        }
        List<CandidateVent> sorted = new ArrayList<>(bestByOutlet.values());
        sorted.sort(NEAREST_FIRST);
        return List.copyOf(sorted);
    }

    /**
     * 按距最近有效泵入口的管道距离从小到大去重并截取前 {@code capacity} 个出风口。
     * 同距离按方块坐标与朝向做确定性排序，避免不同 tick 间抖动切换。
     */
    public static List<CandidateVent> selectNearestVents(List<CandidateVent> candidates, int capacity) {
        if (capacity <= 0 || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<CandidateVent> sorted = deduplicateVents(candidates);
        if (sorted.size() <= capacity) {
            return sorted;
        }
        return List.copyOf(sorted.subList(0, capacity));
    }

    /** 当前管路已启动（开启请求）的烟囱数量是否超出高压水泵可供应上限（仅用于护目镜超限红色高亮）。 */
    public static boolean isVentOverCapacity(int requestedVents, int totalCapacity) {
        return Math.max(0, requestedVents) > Math.max(0, totalCapacity);
    }

    /**
     * 将本分量实际工作的出风口总数 {@code activeVents} 按各台供气机器贡献的配额比例做最大余数法精确分摊，
     * 保证各机份额之和严格等于 {@code activeVents}（单台机器独享精确 {@code activeVents}，多台共担时绝不重复多扣燃料）。
     */
    public static Map<BlockPos, Integer> distributeServedVents(Map<BlockPos, Integer> machineQuotas, int activeVents) {
        if (activeVents <= 0 || machineQuotas == null || machineQuotas.isEmpty()) {
            return Map.of();
        }
        record ShareRow(BlockPos pos, int floorShare, double remainder) {
        }
        int totalQuota = 0;
        for (int q : machineQuotas.values()) {
            if (q > 0) {
                totalQuota += q;
            }
        }
        if (totalQuota <= 0) {
            return Map.of();
        }
        List<ShareRow> rows = new ArrayList<>();
        int assigned = 0;
        for (Map.Entry<BlockPos, Integer> entry : machineQuotas.entrySet()) {
            int quota = entry.getValue();
            if (quota <= 0) {
                continue;
            }
            double exact = (double) activeVents * quota / totalQuota;
            int base = (int) Math.floor(exact);
            rows.add(new ShareRow(entry.getKey().immutable(), base, exact - base));
            assigned += base;
        }
        int remaining = activeVents - assigned;
        rows.sort(Comparator.comparingDouble(ShareRow::remainder).reversed()
                .thenComparingLong(r -> r.pos().asLong()));
        Map<BlockPos, Integer> result = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            ShareRow row = rows.get(i);
            int share = row.floorShare() + (i < remaining ? 1 : 0);
            if (share > 0) {
                result.put(row.pos(), share);
            }
        }
        return result;
    }

    /** 有界连通分量收集结果（供 {@link TrainTubeNetworkManager} 温控遍历与单测共用）。 */
    public record BoundedComponent<N>(List<N> nodes, boolean truncated) {
    }

    /**
     * 共享 {@code globalVisited} 的有界连通分量 BFS（B12）：
     * <ul>
     *   <li>恰好 {@code maxNodes} 个节点的分量完整接受（{@code truncated == false}）；</li>
     *   <li>超过 {@code maxNodes} 或任一节点展开返回 {@code true}（如遇到未加载区块）时，
     *       仍排空队列把整张连通分量全部标入 {@code globalVisited}，彻底杜绝后续种子拆出碎片。</li>
     * </ul>
     */
    public static <N, K> BoundedComponent<N> collectBoundedComponent(
            N seed,
            int maxNodes,
            Function<N, K> keyFn,
            Set<K> globalVisited,
            BiFunction<N, Consumer<N>, Boolean> expandNeighbors) {
        List<N> nodes = new ArrayList<>();
        ArrayDeque<N> queue = new ArrayDeque<>();
        boolean[] truncated = { false };

        if (globalVisited.add(keyFn.apply(seed))) {
            queue.add(seed);
            if (nodes.size() < maxNodes) {
                nodes.add(seed);
            } else {
                truncated[0] = true;
            }
        }
        Consumer<N> emit = neighbor -> {
            if (globalVisited.add(keyFn.apply(neighbor))) {
                queue.add(neighbor);
                if (nodes.size() < maxNodes) {
                    nodes.add(neighbor);
                } else {
                    truncated[0] = true;
                }
            }
        };
        while (!queue.isEmpty()) {
            N current = queue.poll();
            if (Boolean.TRUE.equals(expandNeighbors.apply(current, emit))) {
                truncated[0] = true;
            }
        }
        return new BoundedComponent<>(List.copyOf(nodes), truncated[0]);
    }
}
