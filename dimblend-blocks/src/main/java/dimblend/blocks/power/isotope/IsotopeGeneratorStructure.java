package dimblend.blocks.power.isotope;

import dimblend.blocks.power.PowerLevelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.ChunkEvent;

/**
 * 同位素发电机 3×3×3 多方块的原子拆除与掉落协调。
 *
 * <p>没有控制器字段/成员列表：任意一格（核心或结构块）被挖、爆炸或扳手拆掉时，
 * 用纯几何 {@link IsotopeGeneratorLayout} 反推 27 格坐标，一次清空其余格，只掉 1 个
 * {@code isotope_generator}。</p>
 *
 * <h2>防双掉 / 防递归</h2>
 * <ul>
 *   <li>两方块的 loot table 都是空 pools（原版 {@code playerDestroy} 不产生掉落），无需覆写；</li>
 *   <li>玩家用正确工具且非创造拆除时，方块的 {@code playerWillDestroy} 先调
 *       {@link #recordPlayerBreak} 记下「被拆格该掉 1 个物品」，随后 {@code onRemove} 在
 *       {@code !state.is(newState.getBlock())} 时调 {@link #onCellRemoved}；</li>
 *   <li>坍缩期间 {@link #COLLAPSING} 线程局部守卫把后续 {@code onRemove} 短路，只有原始被拆格
 *       才 {@code popResource}；</li>
 *   <li>结构块/核心用 {@code UPDATE_CLIENTS} 改 {@code ACTIVE} 时同方块判定
 *       {@code state.is(newState.getBlock())} 直接拦掉，不进本类。</li>
 * </ul>
 */
public final class IsotopeGeneratorStructure {
    /** 正在执行坍缩：本线程后续触发的 {@code onRemove} 全部短路。 */
    private static final ThreadLocal<Boolean> COLLAPSING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** 最近一次玩家拆除提示（被拆格位置 + 该格是否掉物品）。 */
    private static final ThreadLocal<BreakHint> PLAYER_BREAK = new ThreadLocal<>();

    private record BreakHint(BlockPos pos, boolean dropItem) {
    }

    private IsotopeGeneratorStructure() {
    }

    /** 由核心/结构块的 {@code playerWillDestroy} 调用：记录这次玩家拆除是否应掉 1 个发电机。 */
    public static void recordPlayerBreak(BlockPos pos, boolean dropItem) {
        PLAYER_BREAK.set(new BreakHint(pos.immutable(), dropItem));
    }

    /** 清理残留的玩家拆除提示（异常路径兜底）。 */
    public static void clearPlayerBreakHint() {
        PLAYER_BREAK.remove();
    }

    /**
     * R2-3 纯判定：整机物品掉落严格绑定到本次拆除实际回收了唯一有效核心。
     * 孤立残留结构块（核心已不在或核心区块未加载无法确认）绝不产生整机掉落，杜绝刷物品。
     */
    public static boolean shouldDropOnRemove(boolean playerWantsDrop, boolean coreClaimed) {
        return playerWantsDrop && coreClaimed;
    }

    /** 检查以 {@code corePos} 为中心的全部 27 格所在区块是否均已加载（非阻塞）。 */
    public static boolean areAllChunksLoaded(ServerLevel level, BlockPos corePos) {
        for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
            BlockPos cell = IsotopeGeneratorLayout.cellPos(corePos, part);
            if (PowerLevelAccess.stateNow(level, cell) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * 原子拆除入口：由核心或结构块的 {@code onRemove} 在 {@code !state.is(newState.getBlock())}
     * 且本格将被替换时调用（只在服务端调用）。
     *
     * <p>跨区块安全（R2-3）：绝不强拉未加载邻区；整机掉落严格绑定到本次拆除实际回收了唯一有效核心
     * （{@code wasCore} 或在已加载区块内实测清掉了 {@link IsotopeGeneratorBlock}）；若有任何结构格或核心格
     * 处于未加载区块，将 {@code corePos} 写入 {@link IsotopeOrphanCleanupData}，区块恢复加载时经
     * {@link #onChunkLoad} 自动收敛清零。</p>
     */
    public static void onCellRemoved(ServerLevel level, BlockPos removedPos, int removedPart, boolean wasCore) {
        if (Boolean.TRUE.equals(COLLAPSING.get())) {
            return;
        }
        BlockPos corePos = IsotopeGeneratorLayout.corePosOf(removedPos, removedPart);
        BreakHint hint = PLAYER_BREAK.get();
        boolean dropItem = hint != null && hint.pos().equals(removedPos) && hint.dropItem();
        boolean coreClaimed = wasCore;
        boolean skippedUnloaded = false;
        COLLAPSING.set(Boolean.TRUE);
        try {
            // 1) 若被拆的是结构块，先核验并回收唯一有效核心（核心不在或未加载则不授予整机掉落）。
            if (!wasCore) {
                BlockState coreState = PowerLevelAccess.stateNow(level, corePos);
                if (coreState == null) {
                    skippedUnloaded = true;
                } else if (coreState.getBlock() instanceof IsotopeGeneratorBlock) {
                    coreClaimed = true;
                    level.setBlock(corePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            // 2) 清掉其余已加载的结构块（跳过被拆格自身；未加载区块记录待清理，不强拉）。
            for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
                if (part == IsotopeGeneratorLayout.CENTER_PART) {
                    continue;
                }
                BlockPos cell = IsotopeGeneratorLayout.cellPos(corePos, part);
                if (cell.equals(removedPos)) {
                    continue;
                }
                BlockState cellState = PowerLevelAccess.stateNow(level, cell);
                if (cellState == null) {
                    skippedUnloaded = true;
                    continue;
                }
                if (IsotopeGeneratorStructuralBlock.matchesPart(cellState, part)) {
                    level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            // 3) 若有未加载格，入队等待区块重载时清理；全部就绪则移除可能存在的旧记录。
            if (skippedUnloaded) {
                IsotopeOrphanCleanupData.get(level).add(corePos);
            } else {
                IsotopeOrphanCleanupData data = IsotopeOrphanCleanupData.get(level);
                if (!data.isEmpty()) {
                    data.remove(corePos);
                }
            }
            // 4) 仅当玩家合法拆除且本次实际回收了唯一有效核心时才掉 1 个整机物品。
            if (shouldDropOnRemove(dropItem, coreClaimed)) {
                Block.popResource(level, removedPos, new ItemStack(IsotopeGenerators.ISOTOPE_GENERATOR_ITEM.get()));
            }
        } finally {
            COLLAPSING.set(Boolean.FALSE);
            PLAYER_BREAK.remove();
        }
    }

    /**
     * 区块加载事件钩子（R2-3）：仅当本维度存在跨区块拆除遗留队列时，清掉触及新加载区块的残留结构块/核心
     * （零掉落）；全部 27 格就绪并清净后从持久化队列移除。
     */
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        IsotopeOrphanCleanupData data = IsotopeOrphanCleanupData.get(serverLevel);
        if (data.isEmpty()) {
            return;
        }
        var chunkPos = event.getChunk().getPos();
        var cores = data.coresTouchingChunk(chunkPos.x, chunkPos.z);
        if (cores.isEmpty()) {
            return;
        }
        COLLAPSING.set(Boolean.TRUE);
        try {
            for (BlockPos corePos : cores) {
                boolean allLoaded = true;
                for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
                    BlockPos cell = IsotopeGeneratorLayout.cellPos(corePos, part);
                    BlockState cellState = PowerLevelAccess.stateNow(serverLevel, cell);
                    if (cellState == null) {
                        allLoaded = false;
                        continue;
                    }
                    if (part == IsotopeGeneratorLayout.CENTER_PART) {
                        if (cellState.getBlock() instanceof IsotopeGeneratorBlock) {
                            serverLevel.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        }
                    } else if (IsotopeGeneratorStructuralBlock.matchesPart(cellState, part)) {
                        serverLevel.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
                if (allLoaded) {
                    data.remove(corePos);
                }
            }
        } finally {
            COLLAPSING.set(Boolean.FALSE);
        }
    }

    /**
     * 切换整台发电机的 {@code ACTIVE} 状态（仅 {@code UPDATE_CLIENTS} 同步客户端）：
     * 全部 27 格均通过 {@link PowerLevelAccess#stateNow} 非阻塞读取；若某角点区块暂未加载，
     * 跳过该格并返回 {@code false} 交由核心 BE 延迟对账。
     *
     * @return 全部 27 格均已加载且对账完毕返回 {@code true}
     */
    public static boolean setActive(ServerLevel level, BlockPos corePos, boolean active) {
        boolean allLoaded = true;
        for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
            BlockPos cell = IsotopeGeneratorLayout.cellPos(corePos, part);
            BlockState state = PowerLevelAccess.stateNow(level, cell);
            if (state == null) {
                allLoaded = false;
                continue;
            }
            if (part == IsotopeGeneratorLayout.CENTER_PART) {
                if (state.getBlock() instanceof IsotopeGeneratorBlock
                        && state.getValue(IsotopeGeneratorBlock.ACTIVE) != active) {
                    level.setBlock(cell, state.setValue(IsotopeGeneratorBlock.ACTIVE, active), Block.UPDATE_CLIENTS);
                }
            } else {
                if (IsotopeGeneratorStructuralBlock.matchesPart(state, part)
                        && state.getValue(IsotopeGeneratorStructuralBlock.ACTIVE) != active) {
                    level.setBlock(cell, state.setValue(IsotopeGeneratorStructuralBlock.ACTIVE, active),
                            Block.UPDATE_CLIENTS);
                }
            }
        }
        return allLoaded;
    }
}