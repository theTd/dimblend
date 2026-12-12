package dimblend.experience.gametest;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.content.fluids.FluidPropagator;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.content.fluids.pump.PumpBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.foundation.ICapabilityProvider;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dimblend.experience.Config;
import dimblend.experience.mixin.compat.create.PipeConnectionSableSourceMixin.SourceAccessor;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 运行时织入检查：管道补水（见 {@code ItemDrainPipeRefill}）开启后分液池水箱在
 * DOWN/侧面/UP 三面都能被 {@code fill} 灌入且同一水箱累加；关闭后三面拒灌、
 * UP 面不再暴露接口（恢复原版）。两处织入点（tick 双向置位 + UP 面 provider）都是
 * 行为级改动，纯函数单测覆盖不到，故在此做运行时验证；翻转用例锁定“开→关”与
 * “关→开”两个转移，防止 closeInsertion 回归空实现假绿。
 *
 * <p>开关翻转用例放独立 batch（{@code pipe_refill_toggle}）顺序执行，避免共享的
 * 全局配置被同批次并发用例互踩；两用例各自开头显式 set 期望值、翻转用例收尾还原。
 * 仅 Create 在场时注册（见 {@code DimBlend#onRegisterGameTests} 的 ModList 守卫），
 * 模板结构见 {@code data/dimblend_experience/structure/item_drain_refill.nbt}
 * （与 {@code copycat_obsidian.nbt} 同构的空平台）。</p>
 */
@GameTestHolder("dimblend_experience")
@PrefixGameTestTemplate(false)
public final class ItemDrainPipeRefillGameTests {

    // The 7x7 train_conduit air template accommodates the five-block pipe line.
    private static final BlockPos SOURCE = new BlockPos(1, 1, 3);
    private static final BlockPos INLET_PIPE = SOURCE.east();
    private static final BlockPos PUMP = INLET_PIPE.east();
    private static final BlockPos OUTLET_PIPE = PUMP.east();
    private static final BlockPos DRAIN = OUTLET_PIPE.east();
    private static final int RECOVERY_TICKS = 80;

    private ItemDrainPipeRefillGameTests() {
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience", timeoutTicks = 200)
    public static void pipeRefillAcceptsFillOnAllFaces(GameTestHelper helper) {
        // 防 run/config 残留 false（或并行的翻转用例）导致假失败
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        BlockPos rel = new BlockPos(1, 1, 1);
        helper.setBlock(rel, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
        // 等 2 tick：tick()V 置位注入需先跑一拍（建块当拍行为初始化在 tick 之前完成）
        helper.runAfterDelay(2, () -> {
            BlockPos abs = helper.absolutePos(rel);
            BlockEntity be = helper.getBlockEntity(rel);
            helper.assertTrue(be != null, "item drain block entity missing");

            int downFilled = fill(helper, abs, Direction.DOWN, 500);
            int sideFilled = fill(helper, abs, Direction.NORTH, 250);
            int upFilled = fill(helper, abs, Direction.UP, 250);
            helper.assertTrue(downFilled == 500, "DOWN fill accepted " + downFilled + "/500");
            helper.assertTrue(sideFilled == 250, "NORTH fill accepted " + sideFilled + "/250");
            helper.assertTrue(upFilled == 250, "UP fill accepted " + upFilled + "/250");

            IFluidHandler view = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, abs, Direction.DOWN);
            helper.assertTrue(view != null, "DOWN fluid view missing");
            helper.assertTrue(view.getFluidInTank(0).getAmount() == 1000,
                    "tank should hold 1000mb after three fills, got " + view.getFluidInTank(0).getAmount());
            helper.succeed();
        });
    }

    @GameTest(template = "item_drain_refill", templateNamespace = "dimblend_experience",
            timeoutTicks = 200, batch = "pipe_refill_toggle")
    public static void switchOffRestoresVanilla(GameTestHelper helper) {
        // 锁定热切换两个转移：构造即禁（原版）→ 开 → 关。先开后放块之后再关，
        // 确保 closeInsertion 的“开→关”路径真的被走到（若先 set(false) 再放块，
        // BE 构造期本就 forbidInsertion，回归 F1 也会假绿）
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        BlockPos rel = new BlockPos(1, 1, 1);
        helper.setBlock(rel, AllBlocks.ITEM_DRAIN.get().defaultBlockState());

        // 第 1 拍（+2 tick）：确认已开——DOWN 面灌入成功即注水门开放
        helper.runAfterDelay(2, () -> {
            BlockPos abs = helper.absolutePos(rel);
            helper.assertTrue(fill(helper, abs, Direction.DOWN, 100) == 100,
                    "DOWN fill must succeed while enabled (precondition for the off transition)");
            Config.ITEM_DRAIN_PIPE_REFILL.set(false);
        });
        // 第 2 拍（+4 tick）：热关闭经 tick()V 置位注入在下一拍生效，断言恢复原版
        helper.runAfterDelay(4, () -> {
            BlockPos abs = helper.absolutePos(rel);

            helper.assertTrue(fill(helper, abs, Direction.DOWN, 500) == 0, "DOWN fill must be rejected when disabled");
            helper.assertTrue(fill(helper, abs, Direction.NORTH, 250) == 0, "NORTH fill must be rejected when disabled");
            helper.assertTrue(fill(helper, abs, Direction.UP, 250) == 0, "UP fill must be rejected when disabled");
            helper.assertTrue(
                    helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, abs, Direction.UP) == null,
                    "UP face must expose no fluid handler when disabled");

            Config.ITEM_DRAIN_PIPE_REFILL.set(true); // 还原，防影响后续批次/复跑
            helper.succeed();
        });
    }

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience",
            timeoutTicks = 200, batch = "pipe_refill_network")
    public static void activeNetworkRefillsAfterSourceCapabilityInvalidation(GameTestHelper helper) {
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        helper.setBlock(DRAIN, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
        IFluidHandler sourceTank = buildPoweredLine(helper);
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = helper.absolutePos(DRAIN);

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(tankAmount(fluidHandler(helper, drainPos, Direction.DOWN)) > 0,
                        "the intact network must fill the drain before invalidation"))
                .thenExecute(() -> {
                    IFluidHandler drain = fluidHandler(helper, drainPos, Direction.DOWN);
                    PipeConnection inlet = connection(helper, INLET_PIPE, Direction.WEST);
                    FlowSource endpoint = sourceOf(inlet);
                    FluidNetwork network = networkOf(inlet);
                    helper.assertTrue(endpoint instanceof FlowSource.FluidHandler && network != null,
                            "the inlet must have a live capability-backed network");
                    ICapabilityProvider<?> stale = networkProvider(network);
                    helper.assertTrue(stale != null && stale == endpoint.provideHandler(),
                            "the existing network must cache the inlet provider");

                    level.invalidateCapabilities(helper.absolutePos(SOURCE));
                    helper.assertTrue(stale.getCapability() == null && endpoint.provideHandler() == null,
                            "NeoForge must invalidate the cached provider and clear it from the FlowSource");
                    drain.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
                    helper.assertTrue(tankAmount(drain) == 0, "the drain must be empty immediately after extraction");
                    int remainingSource = tankAmount(sourceTank);

                    helper.runAfterDelay(RECOVERY_TICKS, () -> {
                        helper.assertTrue(connection(helper, INLET_PIPE, Direction.WEST) == inlet
                                        && sourceOf(inlet) == endpoint && networkOf(inlet) == network,
                                "refill must preserve the inlet, the endpoint and the original network");
                        ICapabilityProvider<?> refreshed = endpoint.provideHandler();
                        helper.assertTrue(refreshed != null && refreshed != stale && refreshed.getCapability() != null,
                                "the original endpoint must rebuild its provider");
                        helper.assertTrue(tankAmount(drain) > 0 && tankAmount(sourceTank) < remainingSource,
                                "the existing network must resume water transfer within 80 ticks");
                        helper.assertTrue(networkProvider(network) == refreshed,
                                "the existing network must bind the rebuilt provider");
                        helper.succeed();
                    });
                });
    }

    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience",
            timeoutTicks = 200, batch = "pipe_refill_network")
    public static void openEndpointRecoversAfterMissedDrainNeighborUpdate(GameTestHelper helper) {
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        buildPoweredLine(helper);
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = helper.absolutePos(DRAIN);

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection outlet = connection(helper, OUTLET_PIPE, Direction.EAST);
                    FlowSource open = sourceOf(outlet);
                    FluidNetwork network = networkOf(connection(helper, INLET_PIPE, Direction.WEST));
                    helper.assertTrue(open instanceof OpenEndedPipe && outlet.comparePressure() > 0
                                    && !outlet.provideOutboundFlow().isEmpty() && hasTarget(network, open),
                            "the live network must route its outbound flow to the open end");
                })
                .thenExecute(() -> {
                    BlockEntity originalPipe = helper.getBlockEntity(OUTLET_PIPE);
                    PipeConnection outlet = connection(helper, OUTLET_PIPE, Direction.EAST);
                    FlowSource open = sourceOf(outlet);
                    helper.assertTrue(level.getBlockState(drainPos).isAir(), "the open end must face air");
                    helper.assertTrue(level.setBlock(drainPos, AllBlocks.ITEM_DRAIN.get().defaultBlockState(),
                                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE),
                            "placing the drain without neighbor updates must succeed");
                    helper.assertTrue(sourceOf(outlet) == open && outlet.comparePressure() > 0,
                            "the existing connection must still have the stale pressurized open endpoint");

                    helper.runAfterDelay(RECOVERY_TICKS, () -> {
                        helper.assertTrue(helper.getBlockEntity(OUTLET_PIPE) == originalPipe,
                                "endpoint recovery must preserve the outlet pipe block entity");
                        helper.assertTrue(sourceOf(connection(helper, OUTLET_PIPE, Direction.EAST))
                                        instanceof FlowSource.FluidHandler,
                                "the outlet must reclassify the drain as a capability target");
                        helper.assertTrue(tankAmount(fluidHandler(helper, drainPos, Direction.DOWN)) > 0,
                                "the stale open end must recover and fill the drain within 80 ticks");
                        helper.succeed();
                    });
                });
    }

    /**
     * 路径 1（漏邻居更新 · OPEN 端 · DOWN 面）：L 形管唯一的开口朝下，先在空气里被分类成
     * {@code OpenEndedPipe}，再把分液池放到正下方且<b>不发邻居更新</b>——旧实现只扫 UP 面，
     * 这一面永远停在开放端；断言 80 tick 内重分类并开始补水。
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience",
            timeoutTicks = 200, batch = "pipe_refill_network")
    public static void downFaceRecoversAfterMissedNeighbourUpdate(GameTestHelper helper) {
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        BlockPos drainBelow = OUTLET_PIPE.below();
        buildPoweredLine(helper, cornerPipeDown());
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = helper.absolutePos(drainBelow);

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection down = connection(helper, OUTLET_PIPE, Direction.DOWN);
                    helper.assertTrue(down != null && sourceOf(down) instanceof OpenEndedPipe,
                            "the downward open end must classify while the drain is still absent");
                })
                .thenExecute(() -> {
                    PipeConnection down = connection(helper, OUTLET_PIPE, Direction.DOWN);
                    FlowSource open = sourceOf(down);
                    helper.assertTrue(level.setBlock(drainPos, AllBlocks.ITEM_DRAIN.get().defaultBlockState(),
                                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE),
                            "placing the drain below without neighbour updates must succeed");
                    helper.assertTrue(sourceOf(down) == open,
                            "the silent placement must leave the stale open end in place");
                    helper.runAfterDelay(RECOVERY_TICKS, () -> {
                        helper.assertTrue(sourceOf(connection(helper, OUTLET_PIPE, Direction.DOWN))
                                        instanceof FlowSource.FluidHandler,
                                "the DOWN face must reclassify the drain as a capability target");
                        helper.assertTrue(tankAmount(fluidHandler(helper, drainPos, Direction.DOWN)) > 0,
                                "the recovered DOWN face must fill the drain within 80 ticks");
                        helper.succeed();
                    });
                });
    }

    /**
     * 路径 1（漏邻居更新 · BLOCKED）：管口东侧先是实心方块（分类 {@code FlowSource.Blocked}），
     * 再被静默换成分液池；断言旧实现只在“空池 + UP 面”才扫的守卫下不会漏掉这一面。
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience",
            timeoutTicks = 200, batch = "pipe_refill_network")
    public static void blockedFaceRecoversAfterDrainReplacesSolidNeighbour(GameTestHelper helper) {
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        helper.setBlock(DRAIN, Blocks.STONE.defaultBlockState());
        buildPoweredLine(helper);
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = helper.absolutePos(DRAIN);

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection outlet = connection(helper, OUTLET_PIPE, Direction.EAST);
                    helper.assertTrue(outlet != null && sourceOf(outlet) instanceof FlowSource.Blocked,
                            "a solid neighbour must classify the outlet as blocked");
                })
                .thenExecute(() -> {
                    PipeConnection outlet = connection(helper, OUTLET_PIPE, Direction.EAST);
                    FlowSource blocked = sourceOf(outlet);
                    helper.assertTrue(level.setBlock(drainPos, AllBlocks.ITEM_DRAIN.get().defaultBlockState(),
                                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE),
                            "replacing the solid neighbour silently must succeed");
                    helper.assertTrue(sourceOf(outlet) == blocked,
                            "the silent replacement must leave the blocked classification in place");
                    helper.runAfterDelay(RECOVERY_TICKS, () -> {
                        helper.assertTrue(sourceOf(connection(helper, OUTLET_PIPE, Direction.EAST))
                                        instanceof FlowSource.FluidHandler,
                                "the blocked face must reclassify the drain as a capability target");
                        helper.assertTrue(tankAmount(fluidHandler(helper, drainPos, Direction.DOWN)) > 0,
                                "the recovered blocked face must fill the drain within 80 ticks");
                        helper.succeed();
                    });
                });
    }

    /**
     * 路径 2（网络焊死旧 FlowSource）：先用 {@code propagateChangedPipe} 清压力→泵重新布压，
     * 让 connection 下一拍换一个全新的 {@code FlowSource.FluidHandler}，而
     * {@code manageFlows} 会把旧 {@link FluidNetwork} 原样复用（`retainedNetwork`）——
     * 旧网络只握着被淘汰的旧端点。此时让旧端点的能力缓存失效（孤儿端点不会再
     * {@code manageSource}，缓存永不重建），只有把网络重新绑到新端点才能续补。
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience",
            timeoutTicks = 300, batch = "pipe_refill_network")
    public static void staleNetworkRebindsAfterSourceReclassification(GameTestHelper helper) {
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        helper.setBlock(DRAIN, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
        buildPoweredLine(helper);
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = helper.absolutePos(DRAIN);
        BlockPos inletPos = helper.absolutePos(INLET_PIPE);
        BlockPos sourcePos = helper.absolutePos(SOURCE);
        IFluidHandler drain = fluidHandler(helper, drainPos, Direction.DOWN);

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(tankAmount(drain) > 0,
                        "the intact line must fill the drain first"))
                .thenExecute(() -> {
                    drain.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
                    FlowSource originalSource = sourceOf(connection(helper, INLET_PIPE, Direction.WEST));
                    helper.assertTrue(originalSource instanceof FlowSource.FluidHandler,
                            "precondition: the inlet must be a capability endpoint");
                    FluidPropagator.propagateChangedPipe(level, inletPos, level.getBlockState(inletPos));
                    helper.runAfterDelay(3, () -> {
                        helper.assertTrue(sourceOf(connection(helper, INLET_PIPE, Direction.WEST)) != originalSource,
                                "re-pressurizing must replace the inlet endpoint instance");
                        level.invalidateCapabilities(sourcePos);
                        // 旧网络在这 3 tick 里可能已经补了一点水：再清空，之后的水只能来自活网络
                        drain.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
                        helper.assertTrue(tankAmount(drain) == 0, "the drain must be empty before the wait");
                        helper.runAfterDelay(RECOVERY_TICKS, () -> {
                            helper.assertTrue(tankAmount(drain) > 0,
                                    "the network must be rebound to the live endpoint and resume filling");
                            helper.succeed();
                        });
                    });
                });
    }

    /**
     * 路径 1（零外压）：泵布压时这一面还是死方块，之后补上分液池却没触发
     * {@code updatePipesOnSide} —— 管口已认成分液池（{@code FlowSource.FluidHandler}）、
     * 池子有空位，但外向压力恒 0。断言自愈重分发一次压力后开始补水。
     */
    @GameTest(template = "train_conduit", templateNamespace = "dimblend_experience",
            timeoutTicks = 200, batch = "pipe_refill_network")
    public static void zeroOutletPressureRecovers(GameTestHelper helper) {
        Config.ITEM_DRAIN_PIPE_REFILL.set(true);
        helper.setBlock(DRAIN, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
        buildPoweredLine(helper);
        ServerLevel level = helper.getLevel();
        BlockPos drainPos = helper.absolutePos(DRAIN);
        BlockPos outletPos = helper.absolutePos(OUTLET_PIPE);
        IFluidHandler drain = fluidHandler(helper, drainPos, Direction.DOWN);

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(tankAmount(drain) > 0,
                        "the intact line must fill the drain first"))
                .thenExecute(() -> {
                    drain.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
                    PipeConnection outlet = connection(helper, OUTLET_PIPE, Direction.EAST);
                    // 模拟“分类已更新但泵从未布压”：清压力后立刻重新分类，不再触发泵
                    outlet.wipePressure();
                    outlet.determineSource(level, outletPos);
                    helper.assertTrue(sourceOf(outlet) instanceof FlowSource.FluidHandler,
                            "the outlet must classify the drain as a capability target");
                    helper.assertTrue(outlet.getPressure()
                            .getSecond() == 0f, "precondition: this face must carry no outward pressure");
                    helper.runAfterDelay(RECOVERY_TICKS, () -> {
                        helper.assertTrue(tankAmount(drain) > 0,
                                "the zero-pressure face must be re-pressurized and fill the drain");
                        helper.succeed();
                    });
                });
    }

    /** WEST+DOWN 的 L 形管：唯一开口朝下（东侧不再有开放端跟分液池抢流量）。 */
    private static BlockState cornerPipeDown() {
        return AllBlocks.FLUID_PIPE.get()
                .defaultBlockState()
                .setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.WEST), true)
                .setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.DOWN), true);
    }

    private static IFluidHandler buildPoweredLine(GameTestHelper helper) {
        return buildPoweredLine(helper, AllBlocks.FLUID_PIPE.get().getAxisState(Direction.Axis.X));
    }

    private static IFluidHandler buildPoweredLine(GameTestHelper helper, BlockState outletState) {
        helper.setBlock(SOURCE, AllBlocks.FLUID_TANK.get().defaultBlockState());
        BlockState pipe = AllBlocks.FLUID_PIPE.get().getAxisState(Direction.Axis.X);
        helper.setBlock(INLET_PIPE, pipe);
        helper.setBlock(PUMP, AllBlocks.MECHANICAL_PUMP.get().defaultBlockState()
                .setValue(PumpBlock.FACING, Direction.EAST));
        helper.setBlock(OUTLET_PIPE, outletState);
        // The motor drives a cog meshed with the pump's integral cog.
        helper.setBlock(PUMP.above(), AllBlocks.COGWHEEL.get().defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        helper.setBlock(PUMP.above().west(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(CreativeMotorBlock.FACING, Direction.EAST));
        IFluidHandler source = fluidHandler(helper, helper.absolutePos(SOURCE), Direction.EAST);
        helper.assertTrue(source != null
                        && source.fill(filteredWater(4000), FluidAction.EXECUTE) == 4000,
                "source tank must hold enough water to exercise the network");
        return source;
    }

    private static IFluidHandler fluidHandler(GameTestHelper helper, BlockPos abs, Direction face) {
        return helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, abs, face);
    }

    private static int tankAmount(IFluidHandler handler) {
        return handler == null ? 0 : handler.getFluidInTank(0).getAmount();
    }

    private static PipeConnection connection(GameTestHelper helper, BlockPos relative, Direction side) {
        FluidTransportBehaviour pipe = BlockEntityBehaviour.get(helper.getLevel(), helper.absolutePos(relative),
                FluidTransportBehaviour.TYPE);
        return pipe == null ? null : pipe.getConnection(side);
    }

    private static FlowSource sourceOf(PipeConnection connection) {
        return connection == null ? null : ((SourceAccessor) connection).dimblend$getSource().orElse(null);
    }

    private static FluidNetwork networkOf(PipeConnection connection) {
        return connection == null ? null
                : (FluidNetwork) ((Optional<?>) readField(PipeConnection.class, connection, "network")).orElse(null);
    }

    private static ICapabilityProvider<?> networkProvider(FluidNetwork network) {
        return (ICapabilityProvider<?>) readField(FluidNetwork.class, network, "source");
    }

    private static boolean hasTarget(FluidNetwork network, FlowSource source) {
        return network != null && ((List<?>) readField(FluidNetwork.class, network, "targets")).stream()
                .anyMatch(target -> ((Pair<?, ?>) target).getSecond() == source);
    }

    private static Object readField(Class<?> declaringClass, Object instance, String name) {
        try {
            Field field = declaringClass.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(instance);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot inspect " + declaringClass.getSimpleName() + "." + name, e);
        }
    }

    private static int fill(GameTestHelper helper, BlockPos abs, Direction face, int mb) {
        IFluidHandler handler = fluidHandler(helper, abs, face);
        if (handler == null) {
            return 0;
        }
        return handler.fill(new FluidStack(Fluids.WATER, mb), FluidAction.EXECUTE);
    }
    private static FluidStack filteredWater(int amount) {
        FluidStack water = new FluidStack(Fluids.WATER, amount);
        dimblend.experience.compat.water.WaterFluids.stamp(water, 1);
        return water;
    }

}
