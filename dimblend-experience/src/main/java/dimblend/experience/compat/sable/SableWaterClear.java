package dimblend.experience.compat.sable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nullable;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Sable 载具上不允许存在水源：纯水源格清成空气、含水方块排干
 * （用户拍板 {@code sable_clear_scope = source_and_waterlogged}，2026-12-13）。
 *
 * <p>两条路径（{@code sable_clear_timing = write_and_sweep_all}）：</p>
 * <ol>
 * <li><b>写入即清</b>：{@code SableWaterClearMixin} 在 {@code Level#setBlock} 入口把落在
 * plot 内的 {@code water[level=0]} 改写成 {@code AIR}、把 {@code WATERLOGGED=true} 改写成
 * {@code false}，桶、管道、发射器、机械手、冰融化、水流成池最终都收敛到这条写入点。
 * 无创造模式豁免、无维度限制。mixin 优先级 900（早于 {@code LimitedWaterMixin} 的
 * 默认 1000）——水源先变空气，G3 有限水那条改写就看不到水源，不会把它降级成
 * {@code flowingWater7} 留在车上。</li>
 * <li><b>存量清扫</b>：本类的 {@code LevelTickEvent.Post} 扫描（每 {@value #SCAN_TICKS}
 * tick、按维度 round-robin 游标、单载具格预算）兜住旧存档 / 组装搬运进来的水源。
 * 组装走 {@code SubLevelAssemblyHelper#moveBlocks}，它直接写
 * {@code LevelChunk#setBlockState}、绕过 {@code Level#setBlock}（字节码核实，见下），
 * 所以车载水箱原样搬进 plot 后只能靠这条清扫收尾。</li>
 * </ol>
 *
 * <p><b>只清 plot 内的格</b>：写入侧靠 {@code Sable.HELPER.getContaining(level, pos)}
 * 判定（{@code SubLevelContainer#getPlot(chunkX, chunkZ)} 是 {@code logPlotSize} 移位 +
 * 定长数组下标，O(1)，不读区块、不触发加载）；清扫侧只遍历
 * {@code plot.getLoadedChunks()}，世界侧的水源与含水方块一个都不碰。</p>
 *
 * <p><b>坐标系</b>（与 {@link SableLavaMelt} / {@code VoidFitVoxelizer} 同口径）：plot 区块
 * 是同一 {@code ServerLevel} 里的真实区块，读写一律用 {@code level} + <b>全局存储坐标</b>
 * ——{@code chunkPos.getMinBlockX() + lx}、{@code SectionPos.sectionToBlockCoord(sectionY) + ly}、
 * {@code chunkPos.getMinBlockZ() + lz}。{@code EmbeddedPlotLevelAccessor} 是中心相对坐标，
 * 喂全局坐标会错址，严禁混用。</p>
 *
 * <p><b>一条死锁纪律</b>（{@code docs/sable-void-fit-chunk-deadlock.md}）：绝不在
 * {@code ChunkEvent.Load} 里写方块。清扫只挂 {@code LevelTickEvent.Post}，只读已加载区块
 * （{@code plot.getLoadedChunks()} 里的 chunk 必然已加载，写它不会拉新区块之外的邻域），
 * 与 {@link SableLavaMelt} 的写入时机同型。</p>
 *
 * <p><b>性能纪律</b>：section 级先用 {@code hasOnlyAir() || !maybeHas(needsClearing)}
 * 按调色板预筛（O(调色板大小)），干 section 整段跳过；单载具单轮最多清
 * {@value #CLEARS_PER_SUB_LEVEL} 格，超了下一轮接着清（大淹水车厢不会一次炸 TPS）；
 * 单载具单轮最多扫 {@value #SECTIONS_PER_SUB_LEVEL} 段 section（section 游标跨轮续扫、
 * 扫完一整遍才回到起点），方块读取量因此是 {@code 16 × 4096} 的常数上界——旧存档里
 * 整片 stale 湿地（含 {@code GlobalPalette}）不会让 5 tick 一轮的代价随车体量增长；
 * 单轮最多扫 {@value #SUB_LEVELS_PER_SCAN} 台载具（游标轮转，多车公平分摊）。</p>
 *
 * <p><b>光照</b>：plot 有自己的 {@code LevelLightEngine}，方块写入喂的是父维度的引擎
 * （见 {@code SablePlotRelight} 的类注释：改方块永远修不好 plot 引擎），所以清完一
 * 台载具的水源后要按 {@code SablePlotRelight.relight(level, subLevel)} 重灌一次——只在
 * 该载具"一整遍 section 扫到底"（section 游标走满全部 chunk）时做一次，避免长排水过程
 * 每轮都重算整套 plot 光照。</p>
 *
 * <p>对 Sable 类型的引用全部收在惰性内部类 {@link Sweep} 里：本类本体只碰原版类型，
 * 单测可以在没有 Sable 的 JVM 里直接加载并调 {@link #clearedState} 一族纯函数
 * （仓库既有口径，见 {@code SablePlacementBanRules}）。</p>
 */
public final class SableWaterClear {

    /** 扫描周期（tick）：每 5 tick 扫一轮，与熔毁/拟合扫描同节律。 */
    private static final int SCAN_TICKS = 5;

    /** 单轮扫描的载具预算：多载具按游标轮转，避免某台大车独占每一轮。 */
    private static final int SUB_LEVELS_PER_SCAN = 2;

    /** 单台载具单轮最多清理的格数：排水中的大车厢分多轮收尾，不一次性重算整套物理/光照。 */
    private static final int CLEARS_PER_SUB_LEVEL = 48;

    /**
     * 单台载具单轮最多"看过"的 section 数。每段 section 最多 16×16×16 = 4096 次状态读取，
     * 所以 5 tick 一轮的方块读取量被钉死在 {@code SECTIONS_PER_SUB_LEVEL × 4096}——
     * <b>与载具体量无关</b>：大车里 stale 的湿调色板（或 {@code GlobalPalette}）再多，
     * 单轮也只按这个预算推进，剩下的由 section 游标跨轮续扫。
     *
     * <p>游标按"chunk 升序 + chunk 内 section 升序"走完一整遍才回到起点；测试载具只有
     * 1 chunk / 1～2 段非空气 section（chunk 共 24 段），16 段的预算足够一遍内扫到，
     * 故 {@link #sweepOnce(ServerLevel)} 在小载具上仍然是确定性的。</p>
     */
    private static final int SECTIONS_PER_SUB_LEVEL = 16;

    /** 由 DimBlend 构造器在 Sable 在场时调用（本类引 Sable 类型，只此一条入口）。 */
    public static void register() {
        NeoForge.EVENT_BUS.addListener(SableWaterClear::onLevelTick);
        NeoForge.EVENT_BUS.addListener(SableWaterClear::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(SableWaterClear::onServerStopped);
    }

    /** 世界卸载：丢掉该维度的轮转位置与 section 游标（重载后从头依序扫，不带着旧快照）。 */
    private static void onLevelUnload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !sableLoaded()) {
            return;
        }
        Sweep.forgetLevel(level.dimension());
    }

    /** 服务器停机：清掉全部扫描状态（游标不跨存档存活）。 */
    private static void onServerStopped(ServerStoppedEvent event) {
        Sweep.forgetAll();
    }

    // —— 纯判定（单测覆盖：不加载 Sable、不启动 Minecraft） ——

    /** 纯水源 water8：{@code Blocks.WATER} 且 {@code LEVEL=0}（与 G3 有限水同口径）。 */
    public static boolean isWaterSource(BlockState state) {
        return state.is(Blocks.WATER) && state.getValue(LiquidBlock.LEVEL) == 0;
    }

    /** 含水方块：带 {@code WATERLOGGED} 属性且为 true（台阶、楼梯、栅栏、海带类方块等）。 */
    public static boolean isWaterlogged(BlockState state) {
        return state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED);
    }

    /** 该状态是否需要清理：纯水源或含水方块。flowing water（{@code LEVEL>0}）不算。 */
    public static boolean needsClearing(BlockState state) {
        return isWaterSource(state) || isWaterlogged(state);
    }

    /**
     * 清理后的状态：纯水源 → {@code AIR}；含水方块 → 同一状态把 {@code WATERLOGGED}
     * 置 false（不换方块、保住朝向/水位等其它属性）。
     *
     * @return {@code null} = 不需要清（流动水、干方块、普通方块一律原样）
     */
    @Nullable
    public static BlockState clearedState(BlockState state) {
        if (isWaterSource(state)) {
            return Blocks.AIR.defaultBlockState();
        }
        if (isWaterlogged(state)) {
            return state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return null;
    }

    /**
     * 该格是否落在任一 Sable 子层级的 plot 内（写入侧判定，O(1)，不读区块）。
     *
     * <p>缺 Sable 时恒 false：对 {@code Sable.HELPER} 的引用只在 {@code isLoaded} 守卫
     * 通过后触达（JVM 惰性解析），本类在没有 Sable 的 JVM 里也能加载。</p>
     */
    public static boolean isInSablePlot(Level level, BlockPos pos) {
        if (level == null || pos == null || !sableLoaded()) {
            return false;
        }
        return Sweep.isInPlot(level, pos);
    }

    /**
     * 跑一轮存量清扫并返回实际清理格数（周期监听与本类 GameTest 共用的唯一入口：
     * 测试要确定性断言，不能只等节拍）。
     */
    public static int sweepOnce(ServerLevel level) {
        if (level == null || level.isClientSide || !sableLoaded()) {
            return 0;
        }
        return Sweep.scanLevel(level);
    }

    /** Sable 在场判定；{@code ModList} 在模组加载完成前为 null，这里一并兜住。 */
    private static boolean sableLoaded() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("sable");
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (level.getGameTime() % SCAN_TICKS != 0L) {
            return;
        }
        // Named profiler section, so /dimblend slowticks can attribute this listener.
        level.getProfiler().push("dimblend:sable_water_clear");
        try {
            sweepOnce(level);
        } finally {
            level.getProfiler().pop();
        }
    }

    /**
     * Sable 类型只在这里出现：缺 Sable 时本类不会被 {@link #register()} 注册，
     * {@link #sweepOnce} 也有 {@code isLoaded} 守卫，故内部类永不解析。
     */
    private static final class Sweep {

        /** 每维度的载具游标（round-robin 起点）。 */
        private static final Map<ResourceKey<Level>, Integer> CURSOR = new HashMap<>();

        /**
         * 每台载具的 section 游标（跨轮续扫，见 {@code SECTIONS_PER_SUB_LEVEL}）。
         *
         * <p>键直接是 {@code ServerSubLevel} 且用 {@link WeakHashMap}：Sable 可能在
         * {@code isRemoved()} 被观察到之前就把子层级从 {@code getAllSubLevels()} 里摘掉，
         * 按 UUID 存的话那条游标再也没人去删，只能等批量清空——而批量清空会丢掉所有还活着的
         * 载具的续扫进度，活跃载具超过上限时后面的车永远轮不到。弱键不存在这个问题：载具失去
         * 强引用后，条目连同游标一起被 GC 回收，既不需要上限也不需要批量清空。</p>
         *
         * <p>前提是值不许反指强引用——{@link SectionCursor} 只存 {@code long[]}/{@code int}/
         * {@code boolean}，不持 {@code ServerSubLevel}、也不持 {@code LevelChunk}。</p>
         */
        private static final Map<ServerSubLevel, SectionCursor> SECTION_CURSORS = new WeakHashMap<>();

        private static final long[] NO_CHUNK_KEYS = new long[0];

        /**
         * 一遍之内按"chunk 升序 + chunk 内 section 升序"续扫；扫到底才重建快照、回到起点。
         *
         * <p>值为 {@code long[]}（{@code ChunkPos#toLong}）而非 {@code LevelChunk[]}：
         * 抓住旧 {@code LevelChunk} 会把整块数据钉在主内存里（区块被卸载/替换后仍然拉活，
         * 写回去还是替换前的实例），而且一旦值反指载具，弱键 {@code SECTION_CURSORS} 就永远
         * 回收不掉。只存坐标键后，扫到某个键时现查已加载区块，查不到就跳过该键——绝不强载。</p>
         */
        private static final class SectionCursor {
            /** 本遍的 chunk 键快照（{@code ChunkPos#toLong}，升序去重；扫完一遍才重建）。 */
            private long[] chunkKeys = NO_CHUNK_KEYS;
            /** 下一个要扫的 chunk 下标；{@code >= chunkKeys.length} 表示本遍已扫完。 */
            private int chunk;
            /** 下一个要扫的 chunk 内 section 下标。 */
            private int section;
            /** 本遍清过格、等整遍扫完补光照（同一遍只补一次）。 */
            private boolean relightPending;
        }

        private static boolean isInPlot(Level level, BlockPos pos) {
            // BlockPos 走 Vec3i 重载：x/z >> 4 得区块坐标，再由 plot 网格数组 O(1) 命中。
            return dev.ryanhcode.sable.Sable.HELPER.getContaining(level, pos) != null;
        }

        /**
         * 世界卸载：丢掉该维度的轮转位置，以及所有属于该维度的 section 游标
         * （重载后从头依序扫，不带着旧快照）。
         *
         * <p>弱键只保证"载具被删后最终会消失"，维度卸载时载具对象可能还活着（别的引用在拉它），
         * 所以要按 {@code subLevel.getLevel()} 显式剔一遍。</p>
         */
        static void forgetLevel(ResourceKey<Level> dimension) {
            CURSOR.remove(dimension);
            SECTION_CURSORS.keySet().removeIf(subLevel -> {
                ServerLevel owner = subLevel.getLevel();
                return owner == null || dimension.equals(owner.dimension());
            });
        }

        /** 服务器停机：全部扫描状态作废。 */
        static void forgetAll() {
            CURSOR.clear();
            SECTION_CURSORS.clear();
        }

        private static int scanLevel(ServerLevel level) {
            ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(level);
            if (container == null) {
                return 0;
            }
            List<ServerSubLevel> current = container.getAllSubLevels();
            if (current.isEmpty()) {
                CURSOR.remove(level.dimension());
                return 0;
            }
            int size = current.size();
            int cursor = Math.floorMod(CURSOR.getOrDefault(level.dimension(), 0), size);
            int cleared = 0;
            int budget = SUB_LEVELS_PER_SCAN;
            int step = 0;
            for (; step < size && budget > 0; step++) {
                ServerSubLevel subLevel = current.get((cursor + step) % size);
                if (subLevel.isRemoved()) {
                    SECTION_CURSORS.remove(subLevel);
                    continue;
                }
                budget--;
                cleared += scanSubLevel(level, subLevel);
            }
            CURSOR.put(level.dimension(), Math.floorMod(cursor + step, size));
            return cleared;
        }

        /**
         * 扫一台载具：单轮最多看 {@value #SECTIONS_PER_SUB_LEVEL} 段 section、最多落笔
         * {@value #CLEARS_PER_SUB_LEVEL} 格；先只读收集待清格（不在遍历 plot 的过程中改写），
         * 再统一落笔。
         *
         * <p>section 预算按游标跨轮续扫。一整遍扫到底（{@code chunk >= chunkKeys.length}）时：
         * 本遍清过格就补一次 {@code SablePlotRelight}，然后作废快照、下一轮重建从头来。
         * 小载具（1 chunk、1～2 段非空气 section）一遍足够在单次调用里扫完，测试口径确定。</p>
         *
         * <p>游标里只有 chunk 坐标键，每段 section 都要现查已加载区块；查不到（{@code getChunkNow}
         * 返回 null，即该区块已卸载）就跳过这个键，绝不为清扫把区块载进来。</p>
         *
         * @return 本轮实际清理格数
         */
        private static int scanSubLevel(ServerLevel level, ServerSubLevel subLevel) {
            LevelPlot plot = subLevel.getPlot();
            if (plot == null) {
                return 0;
            }
            SectionCursor cursor = SECTION_CURSORS.computeIfAbsent(subLevel, key -> new SectionCursor());
            if (cursor.chunk >= cursor.chunkKeys.length) {
                // 首轮或上一遍已扫完：重建 chunk 键快照，开始新的一遍
                cursor.chunkKeys = snapshotChunkKeys(plot);
                cursor.chunk = 0;
                cursor.section = 0;
            }
            if (cursor.chunkKeys.length == 0) {
                finishPass(level, subLevel, cursor);
                return 0;
            }
            List<BlockPos> pending = new ArrayList<>(CLEARS_PER_SUB_LEVEL);
            int scanned = 0;
            while (scanned < SECTIONS_PER_SUB_LEVEL
                    && cursor.chunk < cursor.chunkKeys.length
                    && pending.size() < CLEARS_PER_SUB_LEVEL) {
                long chunkKey = cursor.chunkKeys[cursor.chunk];
                LevelChunk chunk = level.getChunkSource()
                        .getChunkNow(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
                if (chunk == null) {
                    // 区块已卸载：跳过该 chunk，下一轮若重新加载会以同一键续扫
                    cursor.chunk++;
                    cursor.section = 0;
                    continue;
                }
                int sectionCount = chunk.getSectionsCount();
                if (cursor.section >= sectionCount) {
                    cursor.chunk++;
                    cursor.section = 0;
                    continue;
                }
                int baseY = SectionPos.sectionToBlockCoord(
                        chunk.getSectionYFromSectionIndex(cursor.section));
                scanned++;
                if (collectSection(chunk, cursor.section, baseY, pending)) {
                    cursor.section++;
                    if (cursor.section >= sectionCount) {
                        cursor.chunk++;
                        cursor.section = 0;
                    }
                } else {
                    // 清格预算在本段用满：游标停在本段，下一轮从段首继续（已清的格会跳过）
                    break;
                }
            }
            int cleared = applyPending(level, pending);
            if (cleared > 0) {
                cursor.relightPending = true;
            }
            if (cursor.chunk >= cursor.chunkKeys.length) {
                finishPass(level, subLevel, cursor);
            }
            return cleared;
        }

        /**
         * 一整遍扫到底：该遍清过格就补一次 plot 光照，然后作废 chunk 键快照
         * （下一轮重建，sweepOnce 仍返回本遍的清理格数）。
         */
        private static void finishPass(ServerLevel level, ServerSubLevel subLevel, SectionCursor cursor) {
            boolean relight = cursor.relightPending;
            cursor.chunkKeys = NO_CHUNK_KEYS;
            cursor.chunk = 0;
            cursor.section = 0;
            cursor.relightPending = false;
            if (relight) {
                relight(level, subLevel);
            }
        }

        /** 统一落笔：收集到执行之间邻接更新可能已改写本格（同批水流/方块更新），重读后复核。 */
        private static int applyPending(ServerLevel level, List<BlockPos> pending) {
            int cleared = 0;
            for (BlockPos pos : pending) {
                BlockState target = clearedState(level.getBlockState(pos));
                if (target == null) {
                    continue;
                }
                level.setBlock(pos, target, Block.UPDATE_ALL);
                cleared++;
            }
            return cleared;
        }

        /**
         * 本遍的 chunk 键快照，按 {@code ChunkPos#toLong} 升序——不依赖
         * {@code plot.getLoadedChunks()} 的容器迭代序，游标跨轮才能稳定续扫。
         * 只在每遍开始时建一次，预算内不重复遍历整个 plot。
         *
         * <p>只留坐标，不留 {@code LevelChunk}：快照可以在游标里活过很多轮，区块本身却可能
         * 中途卸载或被替换，钉住旧实例等于把整块方块数据连同光照一起留在内存里。</p>
         */
        private static long[] snapshotChunkKeys(LevelPlot plot) {
            var holders = plot.getLoadedChunks();
            if (holders.isEmpty()) {
                return NO_CHUNK_KEYS;
            }
            long[] keys = new long[holders.size()];
            int count = 0;
            for (PlotChunkHolder holder : holders) {
                LevelChunk chunk = holder.getChunk();
                if (chunk != null) {
                    keys[count++] = chunk.getPos().toLong();
                }
            }
            if (count == 0) {
                return NO_CHUNK_KEYS;
            }
            if (count < keys.length) {
                keys = Arrays.copyOf(keys, count);
            }
            Arrays.sort(keys);
            // 防御性去重（plot 容器理论上不会把同一区块给两次，但重复键会让游标在同一块上反复绕）
            int unique = 1;
            for (int i = 1; i < keys.length; i++) {
                if (keys[i] != keys[unique - 1]) {
                    keys[unique++] = keys[i];
                }
            }
            return unique == keys.length ? keys : Arrays.copyOf(keys, unique);
        }

        /**
         * 只读扫一段 section（16×16×16，全局存储坐标），最多收 {@value #CLEARS_PER_SUB_LEVEL} 格。
         *
         * <p>section 级预筛：{@code hasOnlyAir()} 或调色板不含水源/含水方块时整段跳过，
         * 代价只有一次调色板查询。</p>
         *
         * @return 是否扫完了整段（false = 清格预算在本段用满，还有没看完的格）
         */
        private static boolean collectSection(LevelChunk chunk, int sectionIndex, int baseY,
                List<BlockPos> out) {
            LevelChunkSection section = chunk.getSection(sectionIndex);
            if (section.hasOnlyAir() || !section.maybeHas(SableWaterClear::needsClearing)) {
                return true;
            }
            ChunkPos chunkPos = chunk.getPos();
            int minX = chunkPos.getMinBlockX();
            int minZ = chunkPos.getMinBlockZ();
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (!needsClearing(section.getBlockState(lx, ly, lz))) {
                            continue;
                        }
                        out.add(new BlockPos(minX + lx, baseY + ly, minZ + lz));
                        if (out.size() >= CLEARS_PER_SUB_LEVEL) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        /**
         * 重灌该载具 plot 的光照：水有 1/格的透光衰减，清掉水源后 plot 自己的光照引擎
         * 仍是旧值，而 Sable 的方块编辑永远不会喂到 plot 引擎（见 {@code SablePlotRelight}）。
         * 尽力而为：光照失败不得影响清理本身。
         */
        private static void relight(ServerLevel level, ServerSubLevel subLevel) {
            try {
                SablePlotRelight.relight(level, subLevel);
            } catch (RuntimeException | LinkageError ignored) {
                // 结构清干净比光照正确更重要（与 SablePlotRelight 的调用约定一致）
            }
        }
    }

    private SableWaterClear() {
    }
}
