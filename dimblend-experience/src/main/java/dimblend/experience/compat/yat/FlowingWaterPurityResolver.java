package dimblend.experience.compat.yat;

import dev.minhnh.yetanotherthirst.core.thirst.ThirstConfig;

import dimblend.experience.compat.sable.SableWorldPosition;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * {@link FlowingWaterPurityRules} 的 Minecraft 世界桥：只读已加载区块、绝不触发同步加载，
 * 并把 Sable 子层级的坐标投影进"世界 y"再算水源纯度。
 *
 * <h2>零阻塞（dimblend-dev §8.28）</h2>
 * 每一次格子读取都先过 {@code level.getChunkSource().getChunkNow(cx, cz)}：
 * {@code ChunkSource#getChunkNow}（{@code mcsrc-1.21.1/net/minecraft/world/level/chunk/ChunkSource.java:16-19}）
 * 在 {@code ServerChunkCache} 上是只查 LRU + holder 的 Fuchsia 版本（{@code ServerChunkCache.java:169}），
 * <b>不建 future、不 park、不调度生成</b>；{@code ClientChunkCache} 走同一条 {@code getChunk(..., false)}，
 * 而 Sable 的 {@code ServerChunkCacheMixin#getChunkNow} / {@code ClientChunkCacheMixin#getChunk} 会让
 * plot 区块也从子层级容器里取（服务端取不到返回 null，客户端返回 emptyChunk）。
 * 读不到就当作"不可达"，绝不用 {@code level.getBlockState(pos)} 去兜底。
 *
 * <p>连"墙能不能穿"（{@code canPassThroughWall}）用的碰撞形状也只从这份已加载视图里取：
 * 栅栏/墙这类 {@code getCollisionShape} 会回查邻居方块，喂 {@code Level} 就可能顺手同步加载区块
 * （§8.28 的 {@code isFaceSturdy}/{@code getCollisionShape} 变体），所以这里自建一个
 * {@link ChunkView}。</p>
 *
 * <h2>Sable（§8.67 / M3.6）</h2>
 * 遍历一律在<b>原始坐标空间</b>里做（plot 里的水只存在于 plot 坐标），只有"水源纯度按世界 y 判"
 * 这一步把每个水源格 {@link SableWorldPosition#projectBlock} 到世界坐标取 y；
 * 起点的世界 y 也单独投影，用作零水源可达时的回退。这样船上/子层级里的水管网也能正确分档，
 * 且不会像"把整个 pos 投到世界再读方块"那样读到世界里的空气。
 *
 * <h2>客户端短缓存</h2>
 * Jade 每帧都问 {@code WaterPurity#getDisplayPurity}。客户端按
 * {@code (维度隐式 + packedPos + gameTime/5)} 缓存最近 64 格结果（5 tick 正好是
 * {@code FlowingFluid#getTickDelay} 的水流节拍）；服务端一律现算——玩家堵掉脏水瀑布后必须当 tick 生效。
 */
public final class FlowingWaterPurityResolver {

    /** {@link FlowingWaterPurityRules#NOT_FLOWING_WATER} 的本地别名，方便 mixin 侧书写。 */
    public static final int NOT_FLOWING_WATER = FlowingWaterPurityRules.NOT_FLOWING_WATER;

    /** 客户端缓存有效期（tick）= 水的 {@code getTickDelay}。 */
    private static final int CLIENT_CACHE_TICKS = 5;

    /** 客户端缓存的槽位数（2 的幂，直接取低位做槽下标）。 */
    private static final int CLIENT_CACHE_SLOTS = 64;

    /**
     * 只读已加载区块判断这一格是不是炼药锅，绝不触发同步区块加载。
     */
    public static boolean isCauldronAt(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockState(pos).getBlock() instanceof AbstractCauldronBlock;
    }

    /** "没有命中缓存"的哨兵：合法纯度只有 0..3。 */
    private static final int NOT_CACHED = Integer.MIN_VALUE;

    private static final ThreadLocal<ClientCache> CLIENT_CACHE = ThreadLocal.withInitial(ClientCache::new);

    /**
     * 解析一格野生流动水的纯度。
     *
     * @return {@code 0..3}；起点不是"流动水"（炼药锅 / 水源 / 非水方块 / 区块未加载）时返回
     *         {@link #NOT_FLOWING_WATER}，调用方应原样交给 YAT 原逻辑
     */
    public static int resolveFlowingWaterPurity(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return NOT_FLOWING_WATER;
        }

        int minBuildHeight = level.getMinBuildHeight();
        int maxBuildHeight = level.getMaxBuildHeight();
        int startY = pos.getY();
        if (startY < minBuildHeight || startY >= maxBuildHeight) {
            return NOT_FLOWING_WATER;
        }

        LevelChunk startChunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (startChunk == null) {
            return NOT_FLOWING_WATER;
        }
        BlockState startState = startChunk.getBlockState(pos);
        if (startState.getBlock() instanceof AbstractCauldronBlock) {
            // 炼药锅 100% 交回 YAT（含它自己的 BLOCK_PURITY 写回），绝不参与水流图。
            return NOT_FLOWING_WATER;
        }
        FluidState startFluid = startState.getFluidState();
        if (!startFluid.getType().isSame(Fluids.WATER) || startFluid.isSource()) {
            // 水源（含含水方块/海带/海草/气泡柱）、非水方块：一律交回 YAT。
            // 判水用 WaterFluid#isSame（同时认 WATER / FLOWING_WATER，与 getNewLiquid 同口径），
            // 不依赖会随数据包变动的 FluidTags.WATER。
            return NOT_FLOWING_WATER;
        }

        boolean client = level.isClientSide;
        long bucket = client ? level.getGameTime() / CLIENT_CACHE_TICKS : 0L;
        long posKey = pos.asLong();
        ClientCache cache = client ? CLIENT_CACHE.get() : null;
        if (cache != null) {
            int hit = cache.lookup(level, posKey, bucket);
            if (hit != NOT_CACHED) {
                return hit;
            }
        }

        int mountainsY = ThirstConfig.MOUNTAINS_Y;
        int cavesY = ThirstConfig.CAVES_Y;
        int startWorldY = SableWorldPosition.projectBlock(level, pos).getY();

        Grid grid = new Grid(level, minBuildHeight, maxBuildHeight);
        int purity = FlowingWaterPurityRules.resolve(grid, pos.getX(), startY, pos.getZ(),
                startWorldY, mountainsY, cavesY, minBuildHeight, maxBuildHeight);
        if (purity == NOT_FLOWING_WATER) {
            // 起点那一格刚被读的时候还是流动水，走到这里理论上不可能翻案；真翻案就交回 YAT。
            return NOT_FLOWING_WATER;
        }

        if (cache != null) {
            cache.store(level, posKey, bucket, purity);
        }
        return purity;
    }

    /**
     * 上游图的一次性视图：三张表都是"本次解析内"的缓存，跨解析不保留，
     * 所以玩家改一格水，下一次解析立刻看到新状态。
     */
    private static final class Grid implements FlowingWaterPurityRules.Grid {

        private final Level level;
        private final int minBuildHeight;
        private final int maxBuildHeight;
        private final Map<Long, LevelChunk> chunks = new HashMap<>();
        private final Map<Long, FlowingWaterPurityRules.Cell> cells = new HashMap<>(128);
        private final Map<Long, BlockState> states = new HashMap<>(256);
        private final BlockPos.MutableBlockPos readCursor = new BlockPos.MutableBlockPos();
        private final ChunkView view = new ChunkView();

        Grid(Level level, int minBuildHeight, int maxBuildHeight) {
            this.level = level;
            this.minBuildHeight = minBuildHeight;
            this.maxBuildHeight = maxBuildHeight;
        }

        @Override
        @Nullable
        public FlowingWaterPurityRules.Cell cell(int x, int y, int z) {
            Long key = FlowingWaterPurityRules.pack(x, y, z);
            if (this.cells.containsKey(key)) {
                return this.cells.get(key);
            }
            FlowingWaterPurityRules.Cell cell = readCell(x, y, z);
            this.cells.put(key, cell);
            return cell;
        }

        @Override
        public boolean canPass(int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
            Direction direction = direction(fromX, fromY, fromZ, toX, toY, toZ);
            if (direction == null) {
                return false;
            }
            BlockState from = state(fromX, fromY, fromZ);
            BlockState to = state(toX, toY, toZ);
            if (from == null || to == null) {
                return false;
            }
            // 与原版 canPassThroughWall 同式（FlowingFluid.java:215-226）：
            // !Shapes.mergedFaceOccludes(shape(from), shape(to), dir)。
            VoxelShape fromShape = from.getCollisionShape(this.view, new BlockPos(fromX, fromY, fromZ));
            VoxelShape toShape = to.getCollisionShape(this.view, new BlockPos(toX, toY, toZ));
            return !Shapes.mergedFaceOccludes(fromShape, toShape, direction);
        }

        @Nullable
        private FlowingWaterPurityRules.Cell readCell(int x, int y, int z) {
            BlockState state = state(x, y, z);
            if (state == null) {
                return null;
            }
            if (state.getBlock() instanceof AbstractCauldronBlock) {
                // 炼药锅不是水流图里的节点（它不向外流水），别把锅当成"水源"。
                return FlowingWaterPurityRules.notWater();
            }
            FluidState fluid = state.getFluidState();
            if (!fluid.getType().isSame(Fluids.WATER)) {
                return FlowingWaterPurityRules.notWater();
            }
            if (fluid.isSource()) {
                return FlowingWaterPurityRules.source(WaterSourcePurityStore.effective(
                        this.level, chunk(x, z), this.readCursor.set(x, y, z)));
            }
            boolean falling = fluid.hasProperty(FlowingFluid.FALLING)
                    && fluid.getValue(FlowingFluid.FALLING);
            return FlowingWaterPurityRules.flowing(fluid.getAmount(), falling);
        }

        private LevelChunk chunk(int x, int z) {
            long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
            return chunks.computeIfAbsent(key, ignored -> level.getChunkSource().getChunkNow(x >> 4, z >> 4));
        }

        /** 读方块态；{@code null} = 这一格读不到（区块不在内存 / 超出 build height）。 */
        @Nullable
        private BlockState state(int x, int y, int z) {
            if (y < this.minBuildHeight || y >= this.maxBuildHeight) {
                return null;
            }
            Long key = FlowingWaterPurityRules.pack(x, y, z);
            if (this.states.containsKey(key)) {
                return this.states.get(key);
            }
            LevelChunk chunk = chunk(x, z);
            BlockState state = chunk == null ? null : chunk.getBlockState(this.readCursor.set(x, y, z));
            this.states.put(key, state);
            return state;
        }

        /**
         * 给碰撞形状用的只读 {@link BlockGetter}：只认已加载区块，读不到就是 {@code VOID_AIR}。
         * 绝不让 {@code getCollisionShape} 的邻居回查把区块同步加载进来（§8.28）。
         */
        private final class ChunkView implements BlockGetter {

            @Override
            @Nullable
            public BlockEntity getBlockEntity(BlockPos pos) {
                return null;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                BlockState state = Grid.this.state(pos.getX(), pos.getY(), pos.getZ());
                return state == null ? Blocks.VOID_AIR.defaultBlockState() : state;
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                return this.getBlockState(pos).getFluidState();
            }

            @Override
            public int getHeight() {
                return Grid.this.maxBuildHeight - Grid.this.minBuildHeight;
            }

            @Override
            public int getMinBuildHeight() {
                return Grid.this.minBuildHeight;
            }
        }
    }

    /** 相邻两格之间的方向；非 6 邻位返回 {@code null}。 */
    @Nullable
    private static Direction direction(int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        int dx = toX - fromX;
        int dy = toY - fromY;
        int dz = toZ - fromZ;
        if (dx == 0 && dz == 0) {
            if (dy == 1) {
                return Direction.UP;
            }
            if (dy == -1) {
                return Direction.DOWN;
            }
            return null;
        }
        if (dy != 0) {
            return null;
        }
        if (dz == 0) {
            if (dx == 1) {
                return Direction.EAST;
            }
            return dx == -1 ? Direction.WEST : null;
        }
        if (dx != 0) {
            return null;
        }
        if (dz == 1) {
            return Direction.SOUTH;
        }
        return dz == -1 ? Direction.NORTH : null;
    }

    /**
     * 客户端 64 格短缓存。每个线程一份（渲染线程与主线程各一份），不共享可变数组；
     * 只弱引用 {@link Level}，换维度/换存档时靠"owner 不是同一个 Level"整表清空。
     */
    private static final class ClientCache {

        private final long[] posKeys = new long[CLIENT_CACHE_SLOTS];
        private final long[] buckets = new long[CLIENT_CACHE_SLOTS];
        private final int[] values = new int[CLIENT_CACHE_SLOTS];
        private final boolean[] valid = new boolean[CLIENT_CACHE_SLOTS];
        private long generation;
        private WeakReference<Level> owner = new WeakReference<>(null);

        int lookup(Level level, long posKey, long bucket) {
            if (!this.ownedBy(level)) {
                generation = WaterSourceAttachments.clientGeneration;
                Arrays.fill(this.valid, false);
                this.owner = new WeakReference<>(level);
                return NOT_CACHED;
            }
            int slot = slot(posKey);
            if (this.valid[slot] && this.posKeys[slot] == posKey && this.buckets[slot] == bucket) {
                return this.values[slot];
            }
            return NOT_CACHED;
        }

        void store(Level level, long posKey, long bucket, int value) {
            if (!this.ownedBy(level)) {
                generation = WaterSourceAttachments.clientGeneration;
                Arrays.fill(this.valid, false);
                this.owner = new WeakReference<>(level);
            }
            int slot = slot(posKey);
            this.posKeys[slot] = posKey;
            this.buckets[slot] = bucket;
            this.values[slot] = value;
            this.valid[slot] = true;
        }

        private boolean ownedBy(Level level) {
            return this.owner.get() == level && generation == WaterSourceAttachments.clientGeneration;
        }

        private static int slot(long posKey) {
            return (int) (posKey ^ (posKey >>> 32)) & (CLIENT_CACHE_SLOTS - 1);
        }
    }

    private FlowingWaterPurityResolver() {
    }
}
