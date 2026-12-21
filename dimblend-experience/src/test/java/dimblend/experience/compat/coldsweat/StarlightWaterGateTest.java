package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import dimblend.experience.compat.coldsweat.StarlightHeatRules.WaterKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 热泉石邻水门控 {@link StarlightWaterGate} 的服务端非阻塞回归（Wave-2 Blocking #4）：
 *
 * <p>关键场景：邻区 {@code hasChunk == true}（模拟服务端已存在 FULL ticket / holder）但
 * {@code ChunkSource#getChunkNow} 返回 {@code null}（模拟 FULL future 尚未完成、非主线程或区块仍在生成）。
 * 此时温度扫描必须直接跳过该面，<b>绝不</b>回退到加载式 {@code level.getBlockState} / {@code level.getChunk}
 * （源码契约见 {@link StarlightHeatRulesTest#waterGateWiresChunkGuardAndUsesFluidTagsWater()}），也绝不阻塞；
 * 已就绪邻区里的水仍必须正常判定生效。</p>
 */
class StarlightWaterGateTest {

    private static final int Y = 64;

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    /**
     * hasChunk 全部为 true（FULL ticket 在场），但邻区块 (1,0) 的 getChunkNow 返回 null：
     * 即使该区块“内部”存着水（若走到旧 getBlockState 路径就会读到并误判为有水），该面也必须安全跳过，
     * 流体替身一次都不能被调用，整体按无水处理。
     */
    @Test
    void hasChunkTrueButGetChunkNowNullSkipsFaceWithoutAnyFluidRead() {
        withWaterTagBound(() -> {
            BlockPos eastNeighbor = new BlockPos(16, Y, 15);
            FakeChunk unreadyButWouldHaveWater = new FakeChunk()
                    .put(eastNeighbor, Blocks.WATER.defaultBlockState().getFluidState());
            FakeWorld world = new FakeWorld()
                    .ready(new Chunk(0, 0), new FakeChunk())
                    .unready(new Chunk(1, 0), unreadyButWouldHaveWater); // getChunkNow(1,0) -> null

            // 原点 (15,64,15)：东邻 (16,64,15) 落在区块 (1,0)。chunkLoaded 恒 true = hasChunk 报告已加载。
            boolean active = StarlightWaterGate.isActive(
                    15, Y, 15, false,
                    world::hasChunk,
                    world::getChunkNow,
                    world::fluid);

            assertFalse(active, "getChunkNow 未就绪（null）的邻区必须跳过该面，不能回退读方块/区块");
            assertTrue(world.chunkNowQueries.contains(new Chunk(1, 0)),
                    "必须先问过邻区块 (1,0) 的 getChunkNow");
            assertEquals(0, world.fluidCallsFor(new Chunk(1, 0)),
                    "未就绪区块的 LevelChunk 永远拿不到，其流体状态绝不能被读取");
            assertTrue(world.fluidCalls.stream().allMatch(call -> call.chunk() == world.chunks.get(new Chunk(0, 0))),
                    "只允许读取 getChunkNow 已返回的当前区块实例");
        });
    }

    /** 同一个跨边界原点：把区块 (1,0) 标为 getChunkNow 就绪后，东邻的水立刻正常生效。 */
    @Test
    void readyNeighborChunkWaterStillActivates() {
        withWaterTagBound(() -> {
            BlockPos eastNeighbor = new BlockPos(16, Y, 15);
            FakeChunk readyEast = new FakeChunk()
                    .put(eastNeighbor, Blocks.WATER.defaultBlockState().getFluidState());
            FakeWorld world = new FakeWorld()
                    .ready(new Chunk(0, 0), new FakeChunk())
                    .ready(new Chunk(1, 0), readyEast);

            boolean active = StarlightWaterGate.isActive(
                    15, Y, 15, false,
                    world::hasChunk,
                    world::getChunkNow,
                    world::fluid);

            assertTrue(active, "已就绪邻区 (1,0) 的东邻 (16,64,15) 是水源 → ADJACENT_6 必须成立");
            assertEquals(List.of(new FluidCall(readyEast, eastNeighbor)), world.fluidCalls,
                    "东面第一格命中即短路，只读该已就绪区块的该邻格流体");
            assertEquals(List.of(new Chunk(1, 0)), world.chunkNowQueries,
                    "只查询了东邻所在区块 (1,0) 的 getChunkNow");
        });
    }

    /**
     * 东邻 (1,0) 与南邻 (0,1) 都是 hasChunk==true 但 getChunkNow==null（未就绪），
     * 北邻 (15,64,14) 在同区块 (0,0) 且已就绪含水 → 前两个面安全跳过，最后一个面正常让判定成立。
     */
    @Test
    void unreadyFacesAreSkippedWhileAnotherReadyFaceStillFindsWater() {
        withWaterTagBound(() -> {
            BlockPos northNeighbor = new BlockPos(15, Y, 14);
            FakeChunk readyCenter = new FakeChunk()
                    .put(northNeighbor, Blocks.WATER.defaultBlockState().getFluidState());
            FakeChunk unreadyEast = new FakeChunk()
                    .put(new BlockPos(16, Y, 15), Blocks.WATER.defaultBlockState().getFluidState());
            FakeChunk unreadySouth = new FakeChunk()
                    .put(new BlockPos(15, Y, 16), Blocks.WATER.defaultBlockState().getFluidState());
            FakeWorld world = new FakeWorld()
                    .ready(new Chunk(0, 0), readyCenter)
                    .unready(new Chunk(1, 0), unreadyEast)
                    .unready(new Chunk(0, 1), unreadySouth);

            boolean active = StarlightWaterGate.isActive(
                    15, Y, 15, false,
                    world::hasChunk,
                    world::getChunkNow,
                    world::fluid);

            assertTrue(active, "唯一就绪的北邻含水仍应生效");
            assertTrue(world.chunkNowQueries.contains(new Chunk(1, 0)));
            assertTrue(world.chunkNowQueries.contains(new Chunk(0, 1)));
            assertEquals(0, world.fluidCallsFor(new Chunk(1, 0)), "未就绪的东邻区块不得读流体");
            assertEquals(0, world.fluidCallsFor(new Chunk(0, 1)), "未就绪的南邻区块不得读流体");
            assertTrue(world.fluidCalls.contains(new FluidCall(readyCenter, northNeighbor)),
                    "已就绪区块里的北邻水被正常读到");
        });
    }

    /** 负坐标：x=-1 的西邻 x=-2 必须按算术右移落到区块 (-1,0)，就绪后正常读到水。 */
    @Test
    void negativeCoordinateNeighborUsesFloorChunkAndReadsReadyChunkWater() {
        withWaterTagBound(() -> {
            BlockPos westNeighbor = new BlockPos(-2, Y, 0);
            FakeChunk readyWest = new FakeChunk()
                    .put(westNeighbor, Blocks.WATER.defaultBlockState().getFluidState());
            FakeWorld world = new FakeWorld()
                    .ready(new Chunk(0, 0), new FakeChunk())
                    .ready(new Chunk(-1, 0), readyWest);

            boolean active = StarlightWaterGate.isActive(
                    -1, Y, 0, false,
                    world::hasChunk,
                    world::getChunkNow,
                    world::fluid);

            assertTrue(active, "负坐标西邻 (-2,64,0) 在区块 (-1,0) 且已就绪含水 → 必须成立");
            assertEquals(List.of(new Chunk(0, 0), new Chunk(-1, 0)), world.chunkNowQueries,
                    "东邻 (0,64,0) 在 (0,0) 无水，随后西邻 (-2,64,0) 落在 (-1,0)");
            assertTrue(world.fluidCalls.contains(new FluidCall(readyWest, westNeighbor)));
        });
    }

    /** hasChunk 为 false（真正未加载）时，纯规则的区块守卫仍先短路，绝不查询 getChunkNow。 */
    @Test
    void unloadedChunkStillShortCircuitsBeforeGetChunkNow() {
        FakeWorld world = new FakeWorld();
        boolean active = StarlightWaterGate.isActive(
                15, Y, 15, false,
                world::hasChunk,
                (chunkX, chunkZ) -> {
                    throw new AssertionError("hasChunk 未通过时不得查询 getChunkNow: (" + chunkX + "," + chunkZ + ")");
                },
                world::fluid);
        assertFalse(active);
        assertTrue(world.chunkNowQueries.isEmpty());
    }

    // ---------------------------------------------------------------- 替身

    private record Chunk(int x, int z) {
    }

    private record FluidCall(FakeChunk chunk, BlockPos pos) {
    }

    /** 已就绪的 LevelChunk 替身：只提供流体状态（模拟 chunk.getFluidState(neighborPos)），没有 getBlockState。 */
    private static final class FakeChunk {
        private final Map<BlockPos, FluidState> fluids = new HashMap<>();

        private FakeChunk put(BlockPos pos, FluidState state) {
            this.fluids.put(pos, state);
            return this;
        }

        private FluidState getFluidState(BlockPos pos) {
            return this.fluids.get(pos);
        }
    }

    /** 模拟 ServerChunkCache：hasChunk 只看 ticket（可全部为 true），getChunkNow 只返回真正就绪的 chunk，否则 null。 */
    private static final class FakeWorld {
        private final Set<Chunk> loadedChunks = new HashSet<>();
        private final Map<Chunk, FakeChunk> chunks = new HashMap<>();
        private final Set<Chunk> readyChunks = new HashSet<>();
        private final List<Chunk> chunkQueries = new ArrayList<>();
        private final List<Chunk> chunkNowQueries = new ArrayList<>();
        private final List<FluidCall> fluidCalls = new ArrayList<>();

        private FakeWorld ready(Chunk chunk, FakeChunk fakeChunk) {
            this.loadedChunks.add(chunk);
            this.chunks.put(chunk, fakeChunk);
            this.readyChunks.add(chunk);
            return this;
        }

        /** 模拟 FULL ticket 已在（hasChunk=true）但 FULL future 未完成：getChunkNow 返回 null。 */
        private FakeWorld unready(Chunk chunk, FakeChunk fakeChunk) {
            this.loadedChunks.add(chunk);
            this.chunks.put(chunk, fakeChunk);
            return this;
        }

        private boolean hasChunk(int chunkX, int chunkZ) {
            Chunk chunk = new Chunk(chunkX, chunkZ);
            this.chunkQueries.add(chunk);
            return this.loadedChunks.contains(chunk);
        }

        private FakeChunk getChunkNow(int chunkX, int chunkZ) {
            Chunk chunk = new Chunk(chunkX, chunkZ);
            this.chunkNowQueries.add(chunk);
            // 只有 ready(...) 注册的才视为 FULL future 已完成；unready(...) 明确返回 null（不阻塞、不加载）。
            return this.readyChunks.contains(chunk) ? this.chunks.get(chunk) : null;
        }

        private FluidState fluid(FakeChunk chunk, BlockPos pos) {
            this.fluidCalls.add(new FluidCall(chunk, pos));
            return chunk.getFluidState(pos);
        }

        private long fluidCallsFor(Chunk chunk) {
            FakeChunk fake = this.chunks.get(chunk);
            return this.fluidCalls.stream().filter(call -> call.chunk() == fake).count();
        }
    }

    /** 临时绑定 {@code FluidTags.WATER}（Bootstrap 本身不绑数据包标签），结束后还原。 */
    private static void withWaterTagBound(Runnable assertions) {
        var registry = BuiltInRegistries.FLUID;
        Map<TagKey<Fluid>, List<Holder<Fluid>>> previous = new HashMap<>();
        registry.getTags().forEach(pair -> previous.put(pair.getFirst(), pair.getSecond().stream().toList()));
        previous.putIfAbsent(FluidTags.WATER, List.of());
        Map<TagKey<Fluid>, List<Holder<Fluid>>> tags = new HashMap<>(previous);
        tags.put(FluidTags.WATER, List.of(
                Fluids.WATER.builtInRegistryHolder(),
                Fluids.FLOWING_WATER.builtInRegistryHolder()));
        try {
            registry.bindTags(tags);
            assertions.run();
        } finally {
            registry.bindTags(previous);
        }
    }
}