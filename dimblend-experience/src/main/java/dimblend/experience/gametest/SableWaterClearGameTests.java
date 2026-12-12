package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.Config;
import dimblend.experience.compat.sable.SableWaterClear;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Sable 载具"不许有水"的两条路径验收（用户拍板 {@code sable_clear_timing = write_and_sweep_all}
 * / {@code sable_clear_scope = source_and_waterlogged}，2026-12-13）：
 *
 * <ul>
 *   <li>写入口径：{@code Level#setBlock} 落在子层级 plot 内的纯水源 → 空气、含水方块 → 排水；
 *       创造模式水桶、机械手/管道这类"最终都调 setBlock"的入口同样归零水。</li>
 *   <li>存量清扫：{@code LevelTickEvent.Post} 的预算扫描兜住旧存档/组装搬运的水源。</li>
 *   <li>口径边界：流动水（{@code LEVEL>0}）不清、世界侧的水一格不动。</li>
 * </ul>
 *
 * <p>载具形状固定为 3x3 敞口水箱（地板 y=2，y=3/4 两圈围墙，无屋顶）：内部 (2,3,2) 与
 * (2,4,2) 两格空气既在 plot 包围盒内（预载区块覆盖），又四面封闭——放进去的水不会自己
 * 流走，断言窗口里只可能是清理路径把它拿掉。</p>
 *
 * <p><b>存量写入必须绕过 {@code Level#setBlock}</b>：{@code LevelChunkSection#setBlockState}
 * 直写，模拟旧存档/组装搬运落地后的状态（{@code SubLevelAssemblyHelper#moveBlocks} 也是
 * 直写 section，字节码核实见 {@code SableWaterClear} 类注释）。这样"写后仍在"与"清扫后
 * 消失"才能分别证明两条路径各自生效。</p>
 *
 * <p>不加 {@code @GameTestHolder}：本类引用 Sable 类，只由 DimBlend 在 Sable 在场时显式注册
 * （与 {@link SableLavaMeltGameTests} 同口径）。每条用例独占一个 batch：batch 内是并发执行，
 * 而本套件要翻 {@code LIMITED_WATER} 做优先级/隔离对照，独占 batch 让它们串行、互不踩值。</p>
 */
@PrefixGameTestTemplate(false)
public final class SableWaterClearGameTests {

    private static final String TEMPLATE = "item_drain_refill";
    private static final String NAMESPACE = "dimblend_experience";

    /** 敞口水箱内部下格（水源目标位）。 */
    private static final BlockPos TANK_WATER_REL = new BlockPos(2, 3, 2);
    /** 敞口水箱内部上格（含水台阶目标位）。 */
    private static final BlockPos TANK_SLAB_REL = new BlockPos(2, 4, 2);
    /** 水箱地板格：清扫不得波及的对照组。 */
    private static final BlockPos TANK_FLOOR_REL = new BlockPos(2, 2, 2);
    /** 水箱外的世界格（不该被任何路径碰到）。 */
    private static final BlockPos WORLD_WATER_REL = new BlockPos(0, 2, 0);
    private static final BlockPos WORLD_SLAB_REL = new BlockPos(0, 3, 0);

    // —— 用例 1：创造模式水桶（真实 BucketItem 路径）——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_bucket",
            timeoutTicks = 400)
    public static void creativeWaterBucketLeavesNoWaterOnVehicle(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        // 让 G3 有限水同时在场：水源必须先被本 hook 清掉，否则会被降级成 flowingWater7 留在车上
        Config.LIMITED_WATER.set(true);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        List<ServerPlayer> spawned = new ArrayList<>();
        try {
            BlockPos inside = plotPos(helper, assembled, TANK_WATER_REL);
            helper.assertTrue(level.getBlockState(inside).isAir(),
                    "水箱内部组装后应是空气: " + level.getBlockState(inside));
            ServerPlayer creative = GameTestPlayers.spawn(helper, GameType.CREATIVE,
                    helper.absolutePos(TANK_WATER_REL).getCenter().add(2.0D, 0.0D, 0.0D));
            spawned.add(creative);
            ((BucketItem) Items.WATER_BUCKET).emptyContents(creative, level, inside, null,
                    new ItemStack(Items.WATER_BUCKET));
            helper.assertTrue(level.getBlockState(inside).isAir(),
                    "创造模式水桶倒在载具内必须不留水（含 flowingWater7）: " + level.getBlockState(inside));
            helper.assertTrue(level.getFluidState(inside).isEmpty(),
                    "载具内不得留下任何流体: " + level.getFluidState(inside));
            helper.succeed();
        } finally {
            GameTestPlayers.removeAll(helper, spawned);
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        }
    }

    // —— 用例 2：纯写入口径（直接 setBlock 水源）——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_write",
            timeoutTicks = 400)
    public static void waterSourceWrittenIntoVehicleBecomesAir(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        Config.LIMITED_WATER.set(true);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        try {
            BlockPos inside = plotPos(helper, assembled, TANK_WATER_REL);
            helper.assertTrue(level.getBlockState(inside).isAir(), "前置：水箱内部应为空气");
            // 返回 false = 最终状态与写入前一致：正是"水源被就地改写成空气"的签名
            helper.assertFalse(level.setBlock(inside, Blocks.WATER.defaultBlockState(),
                            Block.UPDATE_ALL),
                    "落在载具内的水源必须被改写掉（写入后状态未变 → setBlock 返回 false）");
            helper.assertTrue(level.getBlockState(inside).isAir(),
                    "载具内的纯水源必须变成空气: " + level.getBlockState(inside));
            helper.assertTrue(level.getFluidState(inside).isEmpty(),
                    "载具内不得留下水: " + level.getFluidState(inside));
            helper.succeed();
        } finally {
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        }
    }

    // —— 用例 3：含水方块只排水 ——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_waterlogged",
            timeoutTicks = 400)
    public static void waterloggedBlockOnVehicleIsDrainedButKept(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        Config.LIMITED_WATER.set(true);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        try {
            BlockPos inside = plotPos(helper, assembled, TANK_SLAB_REL);
            BlockState waterlogged = Blocks.OAK_SLAB.defaultBlockState()
                    .setValue(SlabBlock.WATERLOGGED, true);
            level.setBlock(inside, waterlogged, Block.UPDATE_ALL);
            BlockState now = level.getBlockState(inside);
            helper.assertTrue(now.is(Blocks.OAK_SLAB), "含水方块不得被换成别的方块: " + now);
            helper.assertFalse(SableWaterClear.isWaterlogged(now), "载具内的含水方块必须排干: " + now);
            helper.assertTrue(level.getFluidState(inside).isEmpty(),
                    "排干后该格不得有流体: " + level.getFluidState(inside));
            helper.succeed();
        } finally {
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        }
    }

    // —— 用例 4：流动水不在口径内 ——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_flowing",
            timeoutTicks = 400)
    public static void flowingWaterOnVehicleIsLeftAlone(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        Config.LIMITED_WATER.set(false);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        try {
            BlockPos inside = plotPos(helper, assembled, TANK_WATER_REL);
            BlockState flowing = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1);
            helper.assertTrue(level.setBlock(inside, flowing, Block.UPDATE_ALL),
                    "前置：流动水写入应生效（不在清理口径内）");
            BlockState now = level.getBlockState(inside);
            helper.assertTrue(now.is(Blocks.WATER) && now.getValue(LiquidBlock.LEVEL) == 1,
                    "载具内的流动水必须原样保留（源没了由原版流体 tick 自己排干）: " + now);
            helper.succeed();
        } finally {
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        }
    }

    // —— 用例 5：存量清扫（旧存档 / 组装搬运落地后的水源）——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_sweep",
            timeoutTicks = 400)
    public static void legacyWaterInsideVehicleIsSwept(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        Config.LIMITED_WATER.set(false);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        try {
            BlockPos waterPos = plotPos(helper, assembled, TANK_WATER_REL);
            BlockPos slabPos = plotPos(helper, assembled, TANK_SLAB_REL);
            BlockPos floorPos = plotPos(helper, assembled, TANK_FLOOR_REL);

            writeLegacy(level, waterPos, Blocks.WATER.defaultBlockState());
            writeLegacy(level, slabPos, Blocks.OAK_SLAB.defaultBlockState()
                    .setValue(SlabBlock.WATERLOGGED, true));

            // 直写 section 绕过了写入钩子：两者此刻必须还在（否则写入口径越界了）
            helper.assertTrue(level.getBlockState(waterPos).is(Blocks.WATER),
                    "存量水源必须原样落地（直写 section 绕过 setBlock）: " + level.getBlockState(waterPos));
            helper.assertTrue(SableWaterClear.isWaterlogged(level.getBlockState(slabPos)),
                    "存量含水台阶必须原样落地: " + level.getBlockState(slabPos));

            int cleared = 0;
            for (int pass = 0; pass < 64 && (!level.getBlockState(waterPos).isAir()
                    || SableWaterClear.isWaterlogged(level.getBlockState(slabPos))); pass++) {
                cleared += SableWaterClear.sweepOnce(level);
            }
            helper.assertTrue(cleared >= 2, "清扫必须报告至少 2 格清理，实际 " + cleared);
            helper.assertTrue(level.getBlockState(waterPos).isAir(),
                    "存量水源必须被清成空气: " + level.getBlockState(waterPos));
            helper.assertTrue(level.getFluidState(waterPos).isEmpty(),
                    "清完不得留下流体: " + level.getFluidState(waterPos));

            BlockState slab = level.getBlockState(slabPos);
            helper.assertTrue(slab.is(Blocks.OAK_SLAB), "含水方块只排水不换方块: " + slab);
            helper.assertFalse(SableWaterClear.isWaterlogged(slab), "存量含水台阶必须排干: " + slab);

            helper.assertTrue(level.getBlockState(floorPos).is(Blocks.STONE),
                    "清扫只动水，不得波及载具壳体: " + level.getBlockState(floorPos));
            helper.succeed();
        } finally {
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        }
    }

    // —— 用例 6：世界侧一格不动（反向隔离）——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_world",
            timeoutTicks = 400)
    public static void worldWaterOutsideVehiclesIsNeverTouched(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        // 关掉 G3，否则世界侧的水源会被它改写，混淆"谁动的"
        Config.LIMITED_WATER.set(false);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        try {
            BlockPos worldWater = helper.absolutePos(WORLD_WATER_REL);
            BlockPos worldSlab = helper.absolutePos(WORLD_SLAB_REL);
            level.setBlock(worldWater, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(worldSlab, Blocks.OAK_SLAB.defaultBlockState()
                    .setValue(SlabBlock.WATERLOGGED, true), Block.UPDATE_ALL);
            helper.assertFalse(SableWaterClear.isInSablePlot(level, worldWater),
                    "前置：世界格不得落在任何 plot 内");

            for (int pass = 0; pass < 8; pass++) {
                SableWaterClear.sweepOnce(level);
            }

            helper.assertTrue(level.getBlockState(worldWater).is(Blocks.WATER),
                    "载具外的水源不得被清扫: " + level.getBlockState(worldWater));
            helper.assertTrue(SableWaterClear.isWaterlogged(level.getBlockState(worldSlab)),
                    "载具外的含水方块不得被排干: " + level.getBlockState(worldSlab));
            helper.succeed();
        } finally {
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        }
    }

    // —— 用例 7：tick 监听真的接上了（不靠直接调 sweepOnce）——

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, batch = "sable_water_clear_tick",
            timeoutTicks = 24000)
    public static void periodicSweepClearsLegacyWaterOnItsOwn(GameTestHelper helper) {
        GameTestSableRules.acquire();
        boolean savedLimitedWater = Config.LIMITED_WATER.get();
        Config.LIMITED_WATER.set(false);
        Assembled assembled = assemble(helper, tankShape());
        ServerLevel level = helper.getLevel();
        // await 是异步的（runAfterDelay 轮询）：成功/失败都由它自己回调 cleanup，
        // 绝不能在方法末尾用 finally 清场——那样会赶在第一轮轮询之前就把载具拆了。
        Runnable cleanup = () -> {
            Config.LIMITED_WATER.set(savedLimitedWater);
            assembled.subLevel().markRemoved();
            GameTestSableRules.release();
        };
        BlockPos waterPos;
        try {
            waterPos = plotPos(helper, assembled, TANK_WATER_REL);
            writeLegacy(level, waterPos, Blocks.WATER.defaultBlockState());
            helper.assertTrue(level.getBlockState(waterPos).is(Blocks.WATER),
                    "存量水源必须原样落地（直写 section 绕过 setBlock）");
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
        BlockPos target = waterPos;
        GameTestSableRules.await(helper, "tick sweep clears legacy water", new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return level.getBlockState(target).isAir();
            }
        }, () -> "waterPos=" + target + " state=" + level.getBlockState(target)
                + " fluid=" + level.getFluidState(target), cleanup, () -> {
            try {
                helper.assertTrue(level.getBlockState(target).isAir(),
                        "周期清扫必须自己（不靠直接调 sweepOnce）把存量水源清成空气: "
                                + level.getBlockState(target));
                helper.assertTrue(level.getFluidState(target).isEmpty(),
                        "清完不得留下流体: " + level.getFluidState(target));
            } catch (RuntimeException | Error e) {
                cleanup.run();
                throw e;
            }
            cleanup.run();
            helper.succeed();
        });
    }

    // —— 组装与坐标 ——

    /**
     * 组装结果：子层级 + 组装瞬间的位姿快照。
     *
     * <p>plot 内坐标由<b>组装瞬间</b>的位姿逆投影得到：之后载具若沉降/漂移，方块在 plot 里
     * 的存储坐标不变，用当前位姿会把断言算到隔壁格。</p>
     */
    private record Assembled(ServerSubLevel subLevel, Pose3d assemblyPose) {
    }

    /**
     * 3x3 敞口水箱：地板 y=2（3x3）、y=3 与 y=4 两圈围墙、无屋顶；内部 (2,3,2)/(2,4,2) 两格
     * 空气。封闭到水只能靠清理路径消失（不会自己流走），且两格都在 plot 包围盒内，
     * 预载区块一定覆盖。
     */
    private static Map<BlockPos, Block> tankShape() {
        Map<BlockPos, Block> shape = new LinkedHashMap<>();
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                shape.put(new BlockPos(x, 2, z), Blocks.STONE);
                if (x != 2 || z != 2) {
                    shape.put(new BlockPos(x, 3, z), Blocks.STONE);
                    shape.put(new BlockPos(x, 4, z), Blocks.STONE);
                }
            }
        }
        return shape;
    }

    /** 异型载具：按坐标排序保证首末为对角，再走统一组装路径（与 SableLavaMelt 同口径）。 */
    private static Assembled assemble(GameTestHelper helper, Map<BlockPos, Block> shape) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> rels = new ArrayList<>(shape.keySet());
        rels.sort(Comparator.comparingInt((BlockPos pos) -> pos.getX())
                .thenComparingInt((BlockPos pos) -> pos.getY())
                .thenComparingInt((BlockPos pos) -> pos.getZ()));
        List<BlockPos> worlds = new ArrayList<>(rels.size());
        for (int index = 0; index < rels.size(); index++) {
            helper.setBlock(rels.get(index), shape.get(rels.get(index)));
            worlds.add(helper.absolutePos(rels.get(index)));
        }
        BlockPos first = worlds.get(0);
        BlockPos last = worlds.get(worlds.size() - 1);
        ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, first, worlds,
                new BoundingBox3i(first, last));
        helper.assertTrue(subLevel != null, "assembly must succeed");
        preloadPlotChunks(level, subLevel);
        return new Assembled(subLevel, new Pose3d(subLevel.logicalPose()));
    }

    /** 同步装载 plot 包围盒覆盖的全部区块（测试载具只有 1 个）。 */
    private static void preloadPlotChunks(ServerLevel level, ServerSubLevel subLevel) {
        BoundingBox3ic box = subLevel.getPlot().getBoundingBox();
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
    }

    /** rel 格在 plot 存储里的固定坐标（全局存储坐标，载具移动后仍有效）。 */
    private static BlockPos plotPos(GameTestHelper helper, Assembled assembled, BlockPos rel) {
        return BlockPos.containing(assembled.assemblyPose()
                .transformPositionInverse(Vec3.atCenterOf(helper.absolutePos(rel))));
    }

    /**
     * 绕过 {@code Level#setBlock} 直写 section：模拟旧存档/组装搬运落地的存量方块
     * （{@code SubLevelAssemblyHelper#moveBlocks} 也是直写 {@code LevelChunk#setBlockState}）。
     */
    private static void writeLegacy(ServerLevel level, BlockPos pos, BlockState state) {
        LevelChunk chunk = level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(pos.getY()));
        section.setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state);
    }

    private SableWaterClearGameTests() {
    }
}
