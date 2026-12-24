package dimblend.experience.gametest;

import com.jesz.createdieselgenerators.CDGBlocks;
import com.jesz.createdieselgenerators.CDGFluids;
import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.DirectionalAxisKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.gauge.GaugeBlockEntity;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 1224 柴油机双端失步的运行时验证（{@code KineticShutdownSyncMixin} 与
 * {@code CdgClientFuelDrainGuardMixin}）。
 *
 * <p>竞态靠把根节点的 {@code validationCountdown} 写成 0 来稳定复现：停机后的下一 tick，
 * {@code validateKinetics} 必定先于 {@code updateGeneratedRotation} 执行。</p>
 *
 * <p>模板 {@code train_conduit} 是 7×7×7 全空气，动力线沿 Z 轴铺在 (3,3,*)。
 * 不加 {@code @GameTestHolder}：引用 CDG 类，只由 DimBlend 在 CDG 在场时显式注册。</p>
 */
@PrefixGameTestTemplate(false)
public final class KineticShutdownSyncGameTests {

    private static final String BATCH = "kinetic_shutdown_sync";
    private static final int START_TICKS = 10;

    private KineticShutdownSyncGameTests() {
    }

    /** 巨型机停机撞上校验：根节点与整条下游必须在同一 tick 清零、退网并发包。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void hugeEngineShutdownRaceStopsWholeNetwork(GameTestHelper helper) {
        BlockPos enginePos = new BlockPos(3, 5, 0);
        BlockPos rootPos = line(0);
        BlockPos stressGauge = line(3);
        BlockPos speedGauge = line(4);
        BlockPos clutch = line(5);
        BlockPos behindClutch = line(6);
        placeHugeEngine(helper, enginePos, rootPos);
        helper.setBlock(line(1), shaft());
        helper.setBlock(line(2), axisZ(AllBlocks.COGWHEEL.get().defaultBlockState()));
        helper.setBlock(stressGauge, gauge(AllBlocks.STRESSOMETER.get().defaultBlockState()));
        helper.setBlock(speedGauge, gauge(AllBlocks.SPEEDOMETER.get().defaultBlockState()));
        helper.setBlock(clutch.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        helper.setBlock(clutch, axisZ(AllBlocks.CLUTCH.get().defaultBlockState())
                .setValue(BlockStateProperties.POWERED, true));
        helper.setBlock(behindClutch, shaft());
        fuel(helper, enginePos);

        List<BlockPos> network = List.of(rootPos, line(1), line(2), stressGauge, speedGauge, clutch);
        helper.runAfterDelay(START_TICKS, () -> {
            for (BlockPos pos : network) {
                helper.assertTrue(speed(helper, pos) != 0.0F, "precondition: must be turning: " + pos);
            }
            helper.assertTrue(dial(helper, speedGauge) != 0.0F, "precondition: speedometer must show a speed");
            helper.assertTrue(speed(helper, behindClutch) == 0.0F, "precondition: clutch must be disengaged");
            helper.assertFalse(kinetic(helper, rootPos).hasSource(), "precondition: engine shaft must be the root");

            stopHugeEngine(helper, enginePos, rootPos);
            validateOnNextTick(helper, rootPos);
            helper.runAfterDelay(1, () -> {
                assertStoppedAndSynced(helper, network);
                helper.assertTrue(dial(helper, stressGauge) == 0.0F, "stressometer dial must return to 0");
                helper.assertTrue(dial(helper, speedGauge) == 0.0F, "speedometer dial must return to 0");
                helper.succeed();
            });
        });
    }

    /** 普通机自己就是根节点，走同一条竞态。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void normalEngineShutdownRaceStopsWholeNetwork(GameTestHelper helper) {
        helper.setBlock(line(0), normalEngine());
        helper.setBlock(line(1), shaft());
        helper.setBlock(line(2), gauge(AllBlocks.SPEEDOMETER.get().defaultBlockState()));
        fuel(helper, line(0));
        List<BlockPos> network = List.of(line(0), line(1), line(2));
        helper.runAfterDelay(START_TICKS, () -> {
            for (BlockPos pos : network) {
                helper.assertTrue(speed(helper, pos) != 0.0F, "precondition: must be turning: " + pos);
            }
            drainAll(helper, line(0));
            validateOnNextTick(helper, line(0));
            helper.runAfterDelay(1, () -> {
                assertStoppedAndSynced(helper, network);
                helper.succeed();
            });
        });
    }

    /** 同轴两台巨型机：停掉根那台，另一台必须接管整条线；再停第二台才整网清零。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void remainingEngineTakesOverThenStopsCleanly(GameTestHelper helper) {
        BlockPos firstEngine = new BlockPos(3, 5, 0);
        BlockPos secondEngine = new BlockPos(3, 5, 3);
        BlockPos firstShaft = line(0);
        BlockPos secondShaft = line(3);
        placeHugeEngine(helper, firstEngine, firstShaft);
        placeHugeEngine(helper, secondEngine, secondShaft);
        for (int z : new int[] {1, 2, 4}) {
            helper.setBlock(line(z), shaft());
        }
        helper.setBlock(line(5), gauge(AllBlocks.SPEEDOMETER.get().defaultBlockState()));
        fuel(helper, firstEngine);
        fuel(helper, secondEngine);
        List<BlockPos> network = List.of(line(0), line(1), line(2), line(3), line(4), line(5));

        helper.runAfterDelay(START_TICKS, () -> {
            boolean firstIsRoot = !kinetic(helper, firstShaft).hasSource();
            helper.assertTrue(firstIsRoot == kinetic(helper, secondShaft).hasSource(),
                    "precondition: exactly one engine shaft must be the root");
            BlockPos rootShaft = firstIsRoot ? firstShaft : secondShaft;
            BlockPos otherShaft = firstIsRoot ? secondShaft : firstShaft;
            stopHugeEngine(helper, firstIsRoot ? firstEngine : secondEngine, rootShaft);
            validateOnNextTick(helper, rootShaft);

            helper.runAfterDelay(3, () -> {
                KineticBlockEntity newRoot = kinetic(helper, otherShaft);
                helper.assertFalse(newRoot.hasSource(), "remaining engine must become the root");
                for (BlockPos pos : network) {
                    KineticBlockEntity member = kinetic(helper, pos);
                    helper.assertTrue(member.getTheoreticalSpeed() == newRoot.getTheoreticalSpeed()
                                    && member.getTheoreticalSpeed() != 0.0F,
                            "remaining engine must keep driving " + pos + ", got " + member.getTheoreticalSpeed());
                    helper.assertTrue(newRoot.network != null && newRoot.network.equals(member.network),
                            "all members must share the new root's network: " + pos);
                }
                stopHugeEngine(helper, firstIsRoot ? secondEngine : firstEngine, otherShaft);
                validateOnNextTick(helper, otherShaft);
                helper.runAfterDelay(1, () -> {
                    assertStoppedAndSynced(helper, network);
                    helper.succeed();
                });
            });
        });
    }

    /** 稳态校验不得产生同步包（禁止周期性刷包）。 */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void validationOfRunningNetworkSendsNothing(GameTestHelper helper) {
        helper.setBlock(line(0), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.SOUTH));
        helper.setBlock(line(1), shaft());
        helper.setBlock(line(2), shaft());
        helper.runAfterDelay(START_TICKS, () -> {
            for (int z = 0; z < 3; z++) {
                helper.assertTrue(speed(helper, line(z)) != 0.0F, "precondition: must be turning: " + line(z));
                validateOnNextTick(helper, line(z));
            }
            helper.runAfterDelay(1, () -> {
                for (int z = 0; z < 3; z++) {
                    helper.assertTrue(speed(helper, line(z)) != 0.0F, "validation must not stop a live network");
                    helper.assertFalse(syncQueued(helper, line(z)), "idle validation must not sync " + line(z));
                }
                helper.succeed();
            });
        });
    }

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void hugeEngineDrainsOnServerOnly(GameTestHelper helper) {
        BlockPos enginePos = new BlockPos(3, 5, 0);
        placeHugeEngine(helper, enginePos, line(0));
        assertDrainsOnServerOnly(helper, enginePos);
    }

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void normalEngineDrainsOnServerOnly(GameTestHelper helper) {
        helper.setBlock(line(0), normalEngine());
        assertDrainsOnServerOnly(helper, line(0));
    }

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience", timeoutTicks = 100, batch = BATCH)
    public static void modularEngineDrainsOnServerOnly(GameTestHelper helper) {
        helper.setBlock(line(0), CDGBlocks.MODULAR_DIESEL_ENGINE.get().defaultBlockState());
        assertDrainsOnServerOnly(helper, line(0));
    }

    /**
     * 无头服务端没有 ClientLevel，所以在单次同步 {@code tick()} 期间把 {@code Level.isClientSide}
     * 临时置真，让真实的 {@code tick()} 走客户端分支，随后立即还原。
     */
    private static void assertDrainsOnServerOnly(GameTestHelper helper, BlockPos enginePos) {
        fuel(helper, enginePos);
        helper.runAfterDelay(START_TICKS, () -> {
            IEngine engine = engine(helper, enginePos);
            helper.assertTrue(engine.enabled(), "precondition: engine must be running");
            Field debt = field(engine.getClass(), "fuelDebt");
            Field clientSide = field(Level.class, "isClientSide");
            int before = engine.getTank().getFluidAmount();

            set(debt, engine, 2.5F);
            set(clientSide, helper.getLevel(), true);
            try {
                engine.self().tick();
            } finally {
                set(clientSide, helper.getLevel(), false);
            }
            helper.assertTrue(engine.getTank().getFluidAmount() == before,
                    "client tick must not drain its tank copy: " + before + " -> "
                            + engine.getTank().getFluidAmount());
            helper.assertTrue((float) get(debt, engine) < 1.0F, "client fuelDebt must not pile up");

            set(debt, engine, 2.5F);
            engine.self().tick();
            helper.assertTrue(engine.getTank().getFluidAmount() == before - 2,
                    "server tick must still burn fuel: " + before + " -> " + engine.getTank().getFluidAmount());
            helper.succeed();
        });
    }

    private static void assertStoppedAndSynced(GameTestHelper helper, List<BlockPos> network) {
        // 先查全部转速：没有修复时，根节点已是 0 而下游还在转，失败信息要能直接指出来
        for (BlockPos pos : network) {
            helper.assertTrue(speed(helper, pos) == 0.0F,
                    "must stop on the same tick: " + pos + ", got " + speed(helper, pos));
        }
        for (BlockPos pos : network) {
            KineticBlockEntity member = kinetic(helper, pos);
            helper.assertTrue(member.network == null, "must leave the dead network: " + pos);
            helper.assertFalse(member.hasSource(), "must drop its source: " + pos);
            helper.assertTrue(syncQueued(helper, pos), "stop must be synced to clients: " + pos);
        }
    }

    /**
     * 本 tick 是否为该坐标排了同步包：{@code sendData} 只往 {@code ChunkHolder.changedBlocksPerSection}
     * 里加坐标，下一 tick 的 {@code broadcastChanges} 才清空。
     */
    private static boolean syncQueued(GameTestHelper helper, BlockPos rel) {
        BlockPos pos = helper.absolutePos(rel);
        try {
            Method visible = ChunkMap.class.getDeclaredMethod("getVisibleChunkIfPresent", long.class);
            visible.setAccessible(true);
            ChunkHolder holder = (ChunkHolder) visible.invoke(
                    helper.getLevel().getChunkSource().chunkMap, ChunkPos.asLong(pos));
            ShortSet[] changed = (ShortSet[]) get(field(ChunkHolder.class, "changedBlocksPerSection"), holder);
            ShortSet section = changed[helper.getLevel().getSectionIndex(pos.getY())];
            return section != null && section.contains(SectionPos.sectionRelativePos(pos));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 与 CDG 停机同路径：油箱见底后引擎从曲轴摘掉登记。 */
    private static void stopHugeEngine(GameTestHelper helper, BlockPos enginePos, BlockPos shaftPos) {
        drainAll(helper, enginePos);
        ((PoweredEngineShaftBlockEntity) kinetic(helper, shaftPos)).removeGenerator(helper.absolutePos(enginePos));
    }

    private static void validateOnNextTick(GameTestHelper helper, BlockPos pos) {
        set(field(KineticBlockEntity.class, "validationCountdown"), kinetic(helper, pos), 0);
    }

    private static void placeHugeEngine(GameTestHelper helper, BlockPos enginePos, BlockPos shaftPos) {
        // 曲轴的 canSurvive 要求 2 格外已有朝向自己的巨型机：先放引擎
        helper.setBlock(enginePos, CDGBlocks.HUGE_DIESEL_ENGINE.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.DOWN));
        helper.setBlock(shaftPos, axisZ(CDGBlocks.POWERED_ENGINE_SHAFT.get().defaultBlockState()));
        helper.assertTrue(engine(helper, enginePos) instanceof HugeDieselEngineBlockEntity huge
                && huge.getShaft() != null, "precondition: huge engine must own its shaft");
    }

    private static void fuel(GameTestHelper helper, BlockPos pos) {
        int filled = engine(helper, pos).getTank().fill(new FluidStack(CDGFluids.DIESEL.get(), 100),
                IFluidHandler.FluidAction.EXECUTE);
        helper.assertTrue(filled == 100, "precondition: engine must accept diesel, filled " + filled);
    }

    private static void drainAll(GameTestHelper helper, BlockPos pos) {
        engine(helper, pos).getTank().drain(Integer.MAX_VALUE, IFluidHandler.FluidAction.EXECUTE);
        helper.assertFalse(engine(helper, pos).enabled(), "precondition: empty engine must be disabled");
    }

    private static IEngine engine(GameTestHelper helper, BlockPos pos) {
        return (IEngine) helper.getLevel().getBlockEntity(helper.absolutePos(pos));
    }

    private static KineticBlockEntity kinetic(GameTestHelper helper, BlockPos pos) {
        return (KineticBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(pos));
    }

    private static float speed(GameTestHelper helper, BlockPos pos) {
        return kinetic(helper, pos).getTheoreticalSpeed();
    }

    private static float dial(GameTestHelper helper, BlockPos pos) {
        return ((GaugeBlockEntity) kinetic(helper, pos)).dialTarget;
    }

    private static BlockPos line(int z) {
        return new BlockPos(3, 3, z);
    }

    private static BlockState shaft() {
        return axisZ(AllBlocks.SHAFT.get().defaultBlockState());
    }

    private static BlockState axisZ(BlockState state) {
        return state.setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
    }

    /** 表盘朝上、旋转轴取 Z（{@code DirectionalAxisKineticBlock#getRotationAxis}）。 */
    private static BlockState gauge(BlockState state) {
        return state.setValue(BlockStateProperties.FACING, Direction.UP)
                .setValue(DirectionalAxisKineticBlock.AXIS_ALONG_FIRST_COORDINATE, false);
    }

    private static BlockState normalEngine() {
        return CDGBlocks.DIESEL_ENGINE.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.SOUTH);
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object get(Field field, Object target) {
        try {
            return field.get(target);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Field field, Object target, Object value) {
        try {
            field.set(target, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
