package dimblend.experience.advancement.guide;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * 列车「车辆装甲」的待结算放置队列（纯逻辑，不碰世界/玩家状态，单测可直接锁定行为）。
 *
 * <p>{@code BlockEvent.EntityPlaceEvent} 即使在 {@code EventPriority.LOWEST} 触发，仍可能被其它同为
 * {@code LOWEST} 的监听器随后取消，NeoForge 会在 {@code CommonHooks.onPlaceItemIntoWorld} 里把本次放置
 * 的方块快照回滚。若在事件回调里直接推进计数，被回滚的放置也会白算（511 时被取消一次就送出卡片）。
 * 因此事件里只把「候选落点 + 期望的方块 id」登记进本队列；等玩家下一 tick（放置流程与回滚都已结束）
 * 再按世界里的真实方块状态结算。</p>
 */
public final class PendingCopycatPlacements {
    /** 一个待结算的候选落点：维度、坐标、放置时期望看到的伪装方块 id 及完整方块状态（防同类合并回滚误计）。 */
    public record Pending(
            ResourceKey<Level> dimension,
            BlockPos pos,
            ResourceLocation expectedBlockId,
            @Nullable Object expectedState) {
        public Pending(ResourceKey<Level> dimension, BlockPos pos, ResourceLocation expectedBlockId) {
            this(dimension, pos, expectedBlockId, null);
        }
    }

    /** 结算时刻世界落点的观测值（方块 id + 完整方块状态）。 */
    public record ObservedBlock(String blockId, @Nullable Object state) {
    }

    private final Map<UUID, List<Pending>> pendingByPlayer = new HashMap<>();

    /**
     * 登记一次候选放置（仅按方块 id 匹配，兼容旧调用）；同一玩家同一 {@code (dimension, pos)} 只保留一条。
     */
    public void enqueue(UUID playerId, ResourceKey<Level> dimension, BlockPos pos, ResourceLocation expectedBlockId) {
        enqueue(playerId, dimension, pos, expectedBlockId, null);
    }

    /**
     * 登记一次候选放置（附带完整方块状态，例如半砖合并前后同为 {@code copycats:copycat_slab}，回滚为单层半砖时
     * 状态不等不会被误算为存活）；同一玩家同一 {@code (dimension, pos)} 只保留一条。
     */
    public void enqueue(
            UUID playerId,
            ResourceKey<Level> dimension,
            BlockPos pos,
            ResourceLocation expectedBlockId,
            @Nullable Object expectedState) {
        if (playerId == null || dimension == null || pos == null || expectedBlockId == null) {
            return;
        }
        List<Pending> pending = pendingByPlayer.computeIfAbsent(playerId, ignored -> new ArrayList<>());
        for (int i = 0; i < pending.size(); i++) {
            Pending existing = pending.get(i);
            if (existing.dimension().equals(dimension) && existing.pos().equals(pos)) {
                pending.set(i, new Pending(dimension, pos, expectedBlockId, expectedState));
                return;
            }
        }
        pending.add(new Pending(dimension, pos, expectedBlockId, expectedState));
    }

    /** 取出并清空某玩家的全部待结算条目（下一 tick 结算用）；没有时返回空列表。 */
    public List<Pending> drain(UUID playerId) {
        List<Pending> drained = pendingByPlayer.remove(playerId);
        return drained == null ? List.of() : List.copyOf(drained);
    }

    /** 登出 / 重置：丢弃某玩家的全部待结算条目。 */
    public void clear(UUID playerId) {
        pendingByPlayer.remove(playerId);
    }

    /** 某玩家当前待结算条目数（诊断 / 单测）。 */
    public int size(UUID playerId) {
        List<Pending> pending = pendingByPlayer.get(playerId);
        return pending == null ? 0 : pending.size();
    }

    public boolean isEmpty() {
        return pendingByPlayer.isEmpty();
    }

    /**
     * 结算统计（纯函数，仅比对 id 的兼容重载）。
     */
    public static int countSurvivors(List<Pending> drained, Function<Pending, String> currentBlockId) {
        if (currentBlockId == null) {
            return 0;
        }
        return countSurvivorsWithState(drained, pending -> {
            String id = currentBlockId.apply(pending);
            return id == null ? null : new ObservedBlock(id, null);
        });
    }

    /**
     * 结算统计（完整状态比对）：{@code currentBlock} 返回该落点此刻世界里的方块 id 与完整 {@code BlockState}；
     * 维度不符或区块未加载时返回 {@code null}（绝不触发区块加载）。当条目带有 {@code expectedState} 时，
     * 必须 id 与完整状态同时一致才算存活（从而拦截单层→双层半砖合并被取消回滚的误计）。
     */
    public static int countSurvivorsWithState(List<Pending> drained, Function<Pending, ObservedBlock> currentBlock) {
        if (drained == null || drained.isEmpty() || currentBlock == null) {
            return 0;
        }
        int survivors = 0;
        for (Pending pending : drained) {
            if (pending == null || pending.expectedBlockId() == null) {
                continue;
            }
            String expected = pending.expectedBlockId().toString();
            if (!GuideTriggerRules.isVehicleArmorCopycat(expected)) {
                continue;
            }
            ObservedBlock observed = currentBlock.apply(pending);
            if (observed == null || !expected.equals(observed.blockId())) {
                continue;
            }
            if (pending.expectedState() != null && !Objects.equals(pending.expectedState(), observed.state())) {
                continue;
            }
            survivors++;
        }
        return survivors;
    }

    /** 把存活数并入累计计数，封顶 {@link GuideTriggerRules#COPYCAT_PLACE_TARGET}（512）；没有存活则原样返回。 */
    public static int settleCount(int placed, int survivors) {
        if (survivors <= 0) {
            return placed;
        }
        return Math.min(GuideTriggerRules.COPYCAT_PLACE_TARGET, placed + survivors);
    }
}