package dimblend.experience.compat.firefightingadd;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * 管道叶轮机真实输液精确刻追踪与对账器（服务端主线程，Batch 0101）：
 * <ul>
 *   <li>记录每个管道/叶轮机坐标最近一次被 Create {@code FluidNetwork} 在 {@code EXECUTE} 阶段真实推送
 *       （{@code fill > 0}）允许流体（水 / 可燃燃料）的游戏刻；</li>
 *   <li>方块实体 tick 期间仅容忍同刻或上一刻（{@code now} / {@code now - 1}，且未被本刻显式失效），
 *       纯用于消除 {@code PipelineTurbineBlockEntity} 与源头管道的同刻执行顺序差，绝不保留多刻宽限；</li>
 *   <li>网络重置、流体切换或本刻未发生真实输液时立刻失效旧坐标；</li>
 *   <li>每个服务端游戏刻尾部（{@link LevelTickEvent.Post}，所有 {@code FluidNetwork} 均已评估完毕）
 *       严格要求 {@code lastFlowTick == now}，首次无输液评估即刻将失流叶轮机转速与应力容量清零。</li>
 * </ul>
 */
public final class PipelineTurbineFlowTracker {

    private static final int PRUNE_THRESHOLD = 1024;
    private static final long STALE_PRUNE_AGE_TICKS = 40L;

    private static final class LevelFlowState {
        final Long2LongOpenHashMap lastFlowTick = new Long2LongOpenHashMap();
        final Long2LongOpenHashMap invalidatedTick = new Long2LongOpenHashMap();
        final LongOpenHashSet activeTurbines = new LongOpenHashSet();

        LevelFlowState() {
            this.lastFlowTick.defaultReturnValue(Long.MIN_VALUE);
            this.invalidatedTick.defaultReturnValue(Long.MIN_VALUE);
        }
    }

    private static final Map<ServerLevel, LevelFlowState> STATES = new IdentityHashMap<>();
    private static boolean registered;

    private PipelineTurbineFlowTracker() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(PipelineTurbineFlowTracker::onLevelTickPost);
        NeoForge.EVENT_BUS.addListener(PipelineTurbineFlowTracker::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(PipelineTurbineFlowTracker::onServerStopping);
    }

    /** 记录 {@code pos} 在本刻真实通过了允许流体（{@code EXECUTE} 阶段 {@code fill > 0}）。 */
    public static void recordActiveFlow(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        long now = level.getGameTime();
        LevelFlowState state = STATES.computeIfAbsent(level, k -> new LevelFlowState());
        long key = pos.asLong();
        state.lastFlowTick.put(key, now);
        state.invalidatedTick.remove(key);
        if (state.lastFlowTick.size() > PRUNE_THRESHOLD) {
            pruneStale(state, now);
        }
    }

    /**
     * 当某条 {@code FluidNetwork} 完成本刻评估却未向 {@code pos} 输送允许流体，或调用 {@code reset()} 时，
     * 立刻失效 {@code pos}（若同一刻内另有其他网络真实输送过 {@code pos}，则不覆盖本刻有效记录）。
     */
    public static void invalidateIfNotFlowedAt(ServerLevel level, BlockPos pos, long nowTick) {
        if (level == null || pos == null) {
            return;
        }
        LevelFlowState state = STATES.get(level);
        if (state == null) {
            return;
        }
        long key = pos.asLong();
        long last = state.lastFlowTick.get(key);
        if (last == nowTick) {
            return;
        }
        state.lastFlowTick.remove(key);
        state.invalidatedTick.put(key, nowTick);
    }

    /** 登记一台正在以正管压运行的叶轮机，以便在首个无输液游戏刻尾部立刻对账停机。 */
    public static void trackActiveTurbine(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        LevelFlowState state = STATES.computeIfAbsent(level, k -> new LevelFlowState());
        state.activeTurbines.add(pos.asLong());
    }

    /** 判断 {@code pos} 在方块实体 tick 期间是否处于真实输送允许流体的活跃状态。 */
    public static boolean hasActiveAllowedFlow(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        LevelFlowState state = STATES.get(level);
        if (state == null) {
            return false;
        }
        long key = pos.asLong();
        return isActiveForBlockEntityRead(
                level.getGameTime(),
                state.lastFlowTick.get(key),
                state.invalidatedTick.get(key));
    }

    /**
     * 方块实体 tick 期纯函数判据：
     * 仅允许本刻（{@code delta == 0}）或上一刻（{@code delta == 1}，应对叶轮机早于源头管道 tick 的同刻顺序差），
     * 且若本刻已被网络无流评估或 {@code reset()} 显式失效，则立刻返回 {@code false}。
     */
    public static boolean isActiveForBlockEntityRead(long nowTick, long lastFlowTick, long invalidatedTick) {
        if (lastFlowTick == Long.MIN_VALUE) {
            return false;
        }
        if (invalidatedTick == nowTick && lastFlowTick < nowTick) {
            return false;
        }
        long delta = nowTick - lastFlowTick;
        return delta == 0L || delta == 1L;
    }

    /** 游戏刻尾部（全部 {@code FluidNetwork} 评估完成后）的严格零宽限判据：必须本刻真实有流。 */
    public static boolean isActiveAtTickEnd(long nowTick, long lastFlowTick) {
        return lastFlowTick != Long.MIN_VALUE && lastFlowTick == nowTick;
    }

    private static void onLevelTickPost(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        LevelFlowState state = STATES.get(level);
        if (state == null || state.activeTurbines.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        var it = state.activeTurbines.iterator();
        while (it.hasNext()) {
            long posLong = it.nextLong();
            long last = state.lastFlowTick.get(posLong);
            if (isActiveAtTickEnd(now, last)) {
                continue;
            }
            it.remove();
            if (last != now) {
                state.lastFlowTick.remove(posLong);
                state.invalidatedTick.put(posLong, now);
            }
            BlockPos pos = BlockPos.of(posLong);
            LevelChunk chunk = level.getChunkSource().getChunkNow(
                    SectionPos.blockToSectionCoord(pos.getX()),
                    SectionPos.blockToSectionCoord(pos.getZ()));
            if (chunk != null && chunk.getBlockEntity(pos) instanceof PipelineTurbineReconcileAccess access) {
                access.dimblend$reconcileZeroFlow();
            }
        }
    }

    private static void pruneStale(LevelFlowState state, long now) {
        var flowIt = state.lastFlowTick.long2LongEntrySet().fastIterator();
        while (flowIt.hasNext()) {
            long last = flowIt.next().getLongValue();
            if (now < last || now - last > STALE_PRUNE_AGE_TICKS) {
                flowIt.remove();
            }
        }
        var invIt = state.invalidatedTick.long2LongEntrySet().fastIterator();
        while (invIt.hasNext()) {
            long inv = invIt.next().getLongValue();
            if (now < inv || now - inv > STALE_PRUNE_AGE_TICKS) {
                invIt.remove();
            }
        }
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            STATES.remove(level);
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        STATES.clear();
    }
}
