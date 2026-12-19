package dimblend.experience.gametest;

import com.mikoalopex.createfirefightingadd.CreateFireFightingAdd;
import com.mikoalopex.createfirefightingadd.content.blocks.fire_hose.FireHoseBlock;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.FluidPropagator;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.content.fluids.pump.PumpBlock;
import com.simibubi.create.content.fluids.pump.PumpBlockEntity;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;

import dimblend.experience.compat.firefighting.PipePressureEpochAccess;
import dimblend.experience.compat.firefighting.WaterIntakeVoidPipes;
import dimblend.experience.compat.water.PipeWaterStatus;
import dimblend.experience.compat.water.WaterFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 虚空超频抽水机主动布压 / 管网输送 / 粒子口径的实机验证（B3 + B4）。
 *
 * <p>void 维度的用例都在 {@code voidscape:void}（y=80 空中）各自独立的强制加载区块里摆块，
 * 结束前（无论成功、失败还是超时，经 {@link GameTestListener}）清空方块并取消强制加载，
 * 避免并行用例在虚空维度撞坐标。仅 {@code -PwithFireHoseWater} 会加载包含
 * {@code voidscape:void} 的预设并置位 {@code dimblend.test.voidFixture}；未置位时虚空用例
 * 直接跳过，主世界对照用例照常运行。该类只在 Create + 消防 addon + YAT 同时在场时注册，
 * 因此开口管道的“空气保持干燥 + 脏水拒绝记录”断言总在 YAT 语境下运行。</p>
 */
@PrefixGameTestTemplate(false)
public final class WaterIntakeVoidGameTests {

    private static final String NS = "dimblend_experience";
    private static final String TEMPLATE = "item_drain_refill";
    private static final ResourceKey<Level> VOID_LEVEL = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.parse("voidscape:void"));
    private static final int VOID_Y = 80;
    private static final float MAX_PRESSURE = 256.01F;

    private static final int CHUNK = 32;

    /**
     * 只把目标区块保持在 ticket level 33（FULL）的测试票据；邻格只会得到 level 34（INACCESSIBLE），
     * 不会像 {@code setChunkForced} 的 level 31 那样把邻格抬到 32（BLOCK_TICKING）永远不掉。
     */
    private static final TicketType<Unit> PIPE_KEEP_LOADED =
            TicketType.create("dimblend_void_pipe_test", (first, second) -> 0);

    private WaterIntakeVoidGameTests() {
    }

    /** 虚空抽水机（无轴、无红石）→ 3 根带 90° 弯的管道 → 流体储罐：脏水必须送到，压力不得累加。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 240)
    public static void voidIntakePushesDirtyWaterThroughPipeIntoTank(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 32, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipe1 = base.east();
        BlockPos pipe2 = base.east(2);
        BlockPos pipe3 = base.east(2).south();
        BlockPos tankPos = base.east(2).south(2);
        registerVoidCleanup(helper, level, 32, CHUNK, intakePos, pipe1, pipe2, pipe3, tankPos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipe1, straightPipe(Direction.Axis.X));
        level.setBlockAndUpdate(pipe2, cornerPipe(Direction.WEST, Direction.SOUTH));
        level.setBlockAndUpdate(pipe3, straightPipe(Direction.Axis.Z));
        level.setBlockAndUpdate(tankPos, AllBlocks.FLUID_TANK.get().defaultBlockState());

        helper.startSequence()
                .thenWaitUntil(() -> {
                    IFluidHandler tank = level.getCapability(
                            Capabilities.FluidHandler.BLOCK, tankPos, Direction.NORTH);
                    helper.assertTrue(tank != null, "the fluid tank must expose its capability");
                    FluidStack fluid = tank.getFluidInTank(0);
                    helper.assertTrue(fluid.getAmount() > 0,
                            "dirty water must arrive in the tank, got " + fluid);
                    helper.assertTrue(WaterFluids.dirty(fluid),
                            "the tank must receive dirty water, got " + fluid);
                    assertBoundedPressure(helper, level, pipe1, Direction.WEST, true, "inlet");
                    assertBoundedPressure(helper, level, pipe3, Direction.SOUTH, false, "outlet");
                    assertBoundedPressure(helper, level, pipe2, Direction.WEST, true, "mid");
                })
                // 持续稳态 25 tick：每 tick 都不许再叠压（任何一面超过 256.01F 立即暴露）。
                .thenIdle(25)
                .thenExecute(() -> {
                    assertBoundedPressure(helper, level, pipe1, Direction.WEST, true, "inlet");
                    assertBoundedPressure(helper, level, pipe3, Direction.SOUTH, false, "outlet");
                    assertBoundedPressure(helper, level, pipe2, Direction.WEST, true, "mid");
                    helper.succeed();
                });
    }

    /** 虚空抽水机 → 管道 → 消防水带（back 朝管道）：带能力的水带必须被当成端点，脏水要送进去。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 200)
    public static void voidIntakePushesDirtyWaterThroughPipeIntoFireHose(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 34, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        BlockPos hosePos = base.east(2);
        registerVoidCleanup(helper, level, 34, CHUNK, intakePos, pipePos, hosePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));
        level.setBlockAndUpdate(hosePos, CreateFireFightingAdd.FIRE_HOSE.get().defaultBlockState()
                .setValue(FireHoseBlock.FACING, Direction.EAST));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    IFluidHandler hose = level.getCapability(
                            Capabilities.FluidHandler.BLOCK, hosePos, Direction.WEST);
                    helper.assertTrue(hose != null, "the fire hose must expose its back capability");
                    FluidStack fluid = hose.getFluidInTank(0);
                    helper.assertTrue(fluid.getAmount() > 0,
                            "dirty water must reach the fire hose, got " + fluid);
                    helper.assertTrue(WaterFluids.dirty(fluid),
                            "the fire hose must receive dirty water, got " + fluid);
                })
                .thenExecute(helper::succeed);
    }

    /**
     * 开口管道必须被识别为合法端点：管内入压 256 且能看到流体从抽水机侧进入；
     * 同时开口空气格必须保持干燥（批次 1220 / Q5：开口端排任何水一律当空创造储罐销毁，
     * 不再记脏水拒绝，{@code blockedWaterFaces() == 0}）。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 140)
    public static void voidIntakePressurizesOpenEndedPipe(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 36, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        BlockPos openEndPos = pipePos.east();
        registerVoidCleanup(helper, level, 36, CHUNK, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the fluid pipe must exist");
                    PipeConnection inlet = pipe.getConnection(Direction.WEST);
                    helper.assertTrue(inlet != null, "the intake-facing pipe connection must exist");
                    float inbound = inboundPressure(inlet);
                    helper.assertTrue(Math.abs(inbound - 256.0F) <= 0.01F,
                            "an open-ended pipe must carry 256 inbound pressure, got " + inbound);
                    helper.assertTrue(pipe.getFlow(Direction.WEST) != null,
                            "an open-ended pipe must show fluid entering from the intake");
                    BlockState openEndState = level.getBlockState(openEndPos);
                    helper.assertTrue(openEndState.is(Blocks.AIR),
                            "the open pipe end must stay dry (water is voided, no water block placed), got " + openEndState);
                    helper.assertTrue(pipe instanceof PipeWaterStatus,
                            "the fluid pipe behaviour must expose dirty-water status");
                    int blocked = ((PipeWaterStatus) pipe).dimblend$blockedWaterFaces();
                    helper.assertTrue(blocked == 0,
                            "the open pipe end must never record a dirty-water rejection, mask=" + blocked);
                })
                .thenExecute(helper::succeed);
    }

    /** 管道拆掉再装回后必须自动重新布压：清空储罐后脏水要再次流入。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 240)
    public static void voidIntakeRecoversAfterPipeBreakAndReplace(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 38, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        BlockPos tankPos = base.east(2);
        registerVoidCleanup(helper, level, 38, CHUNK, intakePos, pipePos, tankPos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));
        level.setBlockAndUpdate(tankPos, AllBlocks.FLUID_TANK.get().defaultBlockState());

        boolean[] replaced = { false };
        helper.startSequence()
                .thenWaitUntil(() -> {
                    IFluidHandler tank = tank(level, tankPos);
                    helper.assertTrue(tank != null && tank.getFluidInTank(0).getAmount() > 0
                                    && WaterFluids.dirty(tank.getFluidInTank(0)),
                            "dirty water must reach the tank before the pipe is broken");
                })
                .thenExecute(() -> {
                    level.setBlockAndUpdate(pipePos, Blocks.AIR.defaultBlockState());
                    helper.runAfterDelay(5, () -> {
                        IFluidHandler tank = tank(level, tankPos);
                        helper.assertTrue(tank != null, "the tank capability must still exist");
                        tank.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
                        helper.assertTrue(tank.getFluidInTank(0).getAmount() == 0,
                                "the tank must be drained before the pipe is replaced");
                        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));
                        replaced[0] = true;
                    });
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(replaced[0], "waiting for the pipe to be replaced");
                    IFluidHandler tank = tank(level, tankPos);
                    helper.assertTrue(tank != null && tank.getFluidInTank(0).getAmount() > 0
                                    && WaterFluids.dirty(tank.getFluidInTank(0)),
                            "dirty water must resume flowing into the tank after the pipe is replaced");
                })
                .thenExecute(helper::succeed);
    }

    /** 预埋 32 压力不得被加成 288：只补差值到 256，且多 tick 稳态后仍保持 256。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 120)
    public static void voidIntakePreservesPreExistingPressureWithoutOvershoot(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 40, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        registerVoidCleanup(helper, level, 40, CHUNK, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                // 先让抽水机把管网布压到位（同时吃掉摆块触发的 Create 管道重算 tick）。
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F,
                            "the void intake must pressurize the pipe before the seed");
                })
                // 模拟既有 32 压力：清掉整管压力后只在入口面埋 32，下一拍必须补差 224 而非再加 256。
                .thenExecute(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the fluid pipe must exist");
                    pipe.wipePressure();
                    pipe.addPressure(Direction.WEST, true, 32.0F);
                })
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F,
                            "the void intake must bring the seeded 32 pressure up to 256");
                })
                .thenExecute(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    float inbound = inlet == null ? 0.0F : inboundPressure(inlet);
                    helper.assertTrue(inbound <= MAX_PRESSURE,
                            "pre-existing 32 pressure must settle at 256, not overshoot to " + inbound);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    float inbound = inlet == null ? 0.0F : inboundPressure(inlet);
                    helper.assertTrue(inbound >= 255.99F && inbound <= MAX_PRESSURE,
                            "steady-state pressure must stay at 256 (not 288), got " + inbound);
                    helper.succeed();
                });
    }

    /** 拆掉虚空抽水机必须释放相邻已加载管道上的压力。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 160)
    public static void voidIntakeBreakReleasesPipePressure(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 42, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        registerVoidCleanup(helper, level, 42, CHUNK, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the fluid pipe must exist");
                    helper.assertTrue(pipe.hasAnyPressure(),
                            "the void intake must pressurize the pipe before removal");
                })
                .thenExecute(() -> level.setBlockAndUpdate(intakePos, Blocks.AIR.defaultBlockState()))
                .thenWaitUntil(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the fluid pipe must remain after the intake is broken");
                    helper.assertTrue(!pipe.hasAnyPressure(),
                            "breaking the void intake must release pressure on the neighboring loaded pipe");
                })
                .thenExecute(helper::succeed);
    }

    /** 跨区块卸载：抽水机所在区块卸载、相邻管道区块保持加载时，必须释放管道上的压力。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 220)
    public static void voidIntakeChunkUnloadReleasesPressureInNeighborChunk(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        int chunkX = 44;
        int chunkZ = CHUNK;
        forceVoidChunk(level, chunkX, chunkZ);
        level.setChunkForced(chunkX + 1, chunkZ, true);
        level.getChunk(chunkX + 1, chunkZ);
        BlockPos intakePos = new BlockPos(chunkX * 16 + 15, VOID_Y, chunkZ * 16 + 4);
        BlockPos pipePos = new BlockPos((chunkX + 1) * 16, VOID_Y, chunkZ * 16 + 4);
        registerVoidCleanup(helper, level, new int[][] { { chunkX, chunkZ }, { chunkX + 1, chunkZ } },
                new int[][] { { chunkX + 1, chunkZ } }, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the pipe in the neighboring chunk must exist");
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the cross-chunk pipe inlet must exist");
                    float inbound = inboundPressure(inlet);
                    helper.assertTrue(inbound >= 255.99F && inbound <= MAX_PRESSURE,
                            "the void intake must pressurize the pipe across the chunk boundary to 256, got "
                                    + inbound);
                })
                .thenExecute(() -> {
                    level.getChunkSource().addRegionTicket(PIPE_KEEP_LOADED,
                            new ChunkPos(chunkX + 1, chunkZ), 0, Unit.INSTANCE);
                    level.setChunkForced(chunkX, chunkZ, false);
                    level.setChunkForced(chunkX + 1, chunkZ, false);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) == null,
                            "the intake chunk must stop being FULL-loaded after its force ticket is removed");
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) != null,
                            "the pipe chunk kept by the region ticket must stay FULL-loaded");
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the neighboring pipe chunk must stay loaded");
                    helper.assertTrue(!pipe.hasAnyPressure(),
                            "unloading the intake chunk must release pressure on the loaded neighboring pipe");
                })
                .thenExecute(helper::succeed);
    }

    /**
     * 释放发生时出口管道区块不在加载态：压力释放必须进待处理表，等管道区块重新回到 FULL 后补清。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 260)
    public static void voidIntakePendingReleaseClearsPressureWhenPipeChunkReturns(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        int chunkX = 50;
        int chunkZ = CHUNK;
        forceVoidChunk(level, chunkX, chunkZ);
        level.setChunkForced(chunkX + 1, chunkZ, true);
        level.getChunk(chunkX + 1, chunkZ);
        BlockPos intakePos = new BlockPos(chunkX * 16 + 15, VOID_Y, chunkZ * 16 + 4);
        BlockPos pipePos = new BlockPos((chunkX + 1) * 16, VOID_Y, chunkZ * 16 + 4);
        registerVoidCleanup(helper, level, new int[][] { { chunkX, chunkZ }, { chunkX + 1, chunkZ } },
                new int[][] { { chunkX, chunkZ } }, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must exist");
                    float inbound = inboundPressure(inlet);
                    helper.assertTrue(inbound >= 255.99F && inbound <= MAX_PRESSURE,
                            "the pipe must carry 256 pressure before the pipe chunk is demoted, got " + inbound);
                })
                .thenExecute(() -> {
                    // 抽水机区块保持 FULL(33)，出口管道区块降到 level 34（getChunkNow == null / isLoaded false）。
                    level.getChunkSource().addRegionTicket(PIPE_KEEP_LOADED,
                            new ChunkPos(chunkX, chunkZ), 0, Unit.INSTANCE);
                    level.setChunkForced(chunkX + 1, chunkZ, false);
                    level.setChunkForced(chunkX, chunkZ, false);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) != null,
                            "the intake chunk kept by the region ticket must stay FULL-loaded");
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) == null,
                            "the pipe chunk must drop out of FULL-load");
                    helper.assertTrue(!level.isLoaded(pipePos),
                            "the pipe position must read as not loaded before the intake releases");
                })
                .thenExecute(() -> {
                    // 出口管道区块此刻未加载：release 只能登记待处理，不能丢失。
                    level.setBlockAndUpdate(intakePos, Blocks.AIR.defaultBlockState());
                })
                .thenExecute(() -> level.setChunkForced(chunkX + 1, chunkZ, true))
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) != null,
                            "the pipe chunk must be back at FULL load");
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the pipe must exist again after the chunk returns");
                    helper.assertTrue(!pipe.hasAnyPressure(),
                            "the pending release must clear pressure once the pipe chunk returns");
                })
                .thenExecute(helper::succeed);
    }

    /**
     * 已加载管道上同时存在普通 Create 机械泵 / 既有非虚空源的 32F 压力时，拆掉虚空抽水机
     * 只能减掉它自己补进去的那一份（224F），必须把那 32F 原样留下，不能整网 wipe 成 0。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 180)
    public static void voidIntakeBreakPreservesRegularPumpPressure(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 52, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        registerVoidCleanup(helper, level, 52, CHUNK, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F,
                            "the void intake must pressurize the pipe before the seed");
                })
                // 模拟同网上普通机械泵/既有非虚空源贡献 32F，让虚空抽水机只补差 224F。
                .thenExecute(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the fluid pipe must exist");
                    pipe.wipePressure();
                    pipe.addPressure(Direction.WEST, true, 32.0F);
                })
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F
                                    && inboundPressure(inlet) <= MAX_PRESSURE,
                            "the void intake must top the seeded 32 pressure up to 256");
                })
                .thenExecute(() -> {
                    level.setBlockAndUpdate(intakePos, Blocks.AIR.defaultBlockState());
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must survive the intake removal");
                    float remaining = inboundPressure(inlet);
                    helper.assertTrue(Math.abs(remaining - 32.0F) <= 0.01F,
                            "breaking the void intake must subtract only its 224F and keep the regular 32F, got "
                                    + remaining);
                    helper.assertTrue(remaining > 0.0F,
                            "the regular pump pressure must not be wiped to 0");
                })
                .thenExecute(helper::succeed);
    }

    /**
     * 卸载管道所在区块后再拆虚空抽水机：待释放表必须持久化逐面贡献，
     * 管道区块回到 FULL 时只减虚空抽水机自己补进去的那一份，真实 Create 机械泵（创造马达 →
     * 齿轮 → 机械泵）提供的压力必须原样保留，且机械泵自身压力不归零。
     *
     * <p>布局严格卡在区块边界：{@code intakePos} 位于 {@code chunkX} 最东一列，真实机械泵、
     * 齿轮、创造马达与出口管全部位于 {@code chunkX + 1}。这样在 {@code chunkX + 1} 掉出 FULL
     * 卸载期间，{@code chunkX} 仍保持 FULL，拆抽水机触发的待释放动作能正常排队；等
     * {@code chunkX + 1} 重新 FULL 时 Create 真正走一遍 {@code propagateChangedPipe}，
     * 该入口的合成压力会被 Create 重置，只有待释放表按逐面贡献精确减法才能保住机械泵贡献。</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 320)
    public static void voidIntakePendingReleasePreservesRegularPumpPressure(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        int chunkX = 54;
        int chunkZ = CHUNK;
        forceVoidChunk(level, chunkX, chunkZ);
        level.setChunkForced(chunkX + 1, chunkZ, true);
        level.getChunk(chunkX + 1, chunkZ);
        BlockPos intakePos = new BlockPos(chunkX * 16 + 15, VOID_Y, chunkZ * 16 + 4);
        PumpNetwork net = placePumpNetwork(level, intakePos);
        registerVoidCleanup(helper, level, new int[][] { { chunkX, chunkZ }, { chunkX + 1, chunkZ } },
                new int[][] { { chunkX, chunkZ } }, net.intakePos(), net.pipePos(), net.pumpPos(),
                net.cogPos(), net.motorPos());

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, net.pipePos(), Direction.WEST);
                    helper.assertTrue(inlet != null, "shared pipe inlet must exist");
                    float pressure = inboundPressure(inlet);
                    helper.assertTrue(pressure >= 255.99F,
                            "the pipe must carry >=256 pressure before the unload, got " + pressure);
                    helper.assertTrue(pumpSpeed(level, net.pumpPos()) > 1.0F,
                            "the mechanical pump must be powered");
                    BlockEntity intake = level.getBlockEntity(net.intakePos());
                    helper.assertTrue(intake != null, "the intake BE must exist");
                    CompoundTag applied = intake.saveWithoutMetadata(level.registryAccess())
                            .getCompound("DimBlendVoidPipeApplied");
                    helper.assertTrue(!applied.getList("contributions", Tag.TAG_COMPOUND).isEmpty(),
                            "the void intake must top up the real pump and persist non-empty contributions");
                })
                .thenExecute(() -> {
                    // 抽水机区块保持 FULL(33)，机械泵区块降到 level 34（未 FULL 加载）。
                    level.getChunkSource().addRegionTicket(PIPE_KEEP_LOADED,
                            new ChunkPos(chunkX, chunkZ), 0, Unit.INSTANCE);
                    level.setChunkForced(chunkX + 1, chunkZ, false);
                    level.setChunkForced(chunkX, chunkZ, false);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) != null,
                            "the intake chunk kept by the region ticket must stay FULL-loaded");
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) == null,
                            "the pump chunk must drop out of FULL-load");
                    helper.assertTrue(!level.isLoaded(net.pipePos()),
                            "the pipe position must read as not loaded before the intake releases");
                })
                .thenExecute(() -> level.setBlockAndUpdate(net.intakePos(), Blocks.AIR.defaultBlockState()))
                .thenIdle(2)
                .thenExecute(() -> level.setChunkForced(chunkX + 1, chunkZ, true))
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) != null,
                            "the pump chunk must be back at FULL load");
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, net.pipePos());
                    helper.assertTrue(pipe != null, "the pipe must exist again after the chunk returns");
                    PipeConnection inlet = pipe.getConnection(Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must exist again after the chunk returns");
                    float remaining = inboundPressure(inlet);
                    helper.assertTrue(remaining >= 32.0F && remaining <= 200.0F,
                            "the pending release must subtract only the void intake's share, keeping the "
                                    + "mechanical pump's pressure in [32F, 200F], got " + remaining);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(pumpSpeed(level, net.pumpPos()) > 1.0F,
                            "the mechanical pump must stay powered after settling");
                    float settled = maxPressure(level, net.pipePos());
                    helper.assertTrue(settled >= 32.0F && settled <= 200.0F,
                            "the mechanical pump's pipe pressure must survive after settling in [32F, 200F], got "
                                    + settled);
                    helper.succeed();
                });
    }

    /**
     * R2 复现：虚空抽水机布压 → Create {@code wipePressure()} 清压（压力纪元递增）→ 新压力源同 tick
     * 重新布 32F → 立刻拆掉虚空抽水机。纪元校验必须让旧贡献释放变成安全空操作，32F 原样保留。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 140)
    public static void voidIntakeBreakAfterWipeDoesNotSubtractNewPressureSource(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 56, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        registerVoidCleanup(helper, level, 56, CHUNK, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F,
                            "the void intake must pressurize the pipe before the wipe");
                })
                .thenExecute(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the fluid pipe must exist");
                    pipe.wipePressure();
                    pipe.addPressure(Direction.WEST, true, 32.0F);
                    level.setBlockAndUpdate(intakePos, Blocks.AIR.defaultBlockState());
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must survive the intake removal");
                    float remaining = inboundPressure(inlet);
                    helper.assertTrue(Math.abs(remaining - 32.0F) <= 0.01F,
                            "breaking the intake after wipePressure must not subtract the new 32F source, got "
                                    + remaining);
                })
                .thenExecute(helper::succeed);
    }

    /**
     * 真实 Create 机械泵（创造马达 → 齿轮 → 机械泵）与虚空抽水机共享同一根管道：
     * (a) 改变虚空抽水机分支拓扑时，只按纪元释放本机贡献，不整网 wipe 机械泵压力；
     * (b) 抽水机存档 NBT 持久化逐面贡献（含 epoch），模拟重载后再拆除仍按纪元精确减法，机械泵压力不归零。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 360)
    public static void voidIntakeTopologyChangeAndReloadPreserveRealMechanicalPump(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);

        BlockPos baseA = forceVoidChunk(level, 58, CHUNK);
        PumpNetwork netA = placePumpNetwork(level, baseA);
        BlockPos branchPos = netA.pipePos().east();
        registerVoidCleanup(helper, level, 58, CHUNK, netA.intakePos(), netA.pipePos(), branchPos,
                netA.pumpPos(), netA.cogPos(), netA.motorPos());

        BlockPos baseB = forceVoidChunk(level, 60, CHUNK);
        PumpNetwork netB = placePumpNetwork(level, baseB);
        registerVoidCleanup(helper, level, 60, CHUNK, netB.intakePos(), netB.pipePos(),
                netB.pumpPos(), netB.cogPos(), netB.motorPos());

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inletA = connection(level, netA.pipePos(), Direction.WEST);
                    helper.assertTrue(inletA != null, "shared pipe inlet must exist");
                    float pressureA = inboundPressure(inletA);
                    helper.assertTrue(pressureA >= 255.99F,
                            "void intake and mechanical pump must pressurize the shared pipe to 256, got "
                                    + pressureA);
                    helper.assertTrue(pumpSpeed(level, netA.pumpPos()) > 1.0F,
                            "the mechanical pump must be driven by the creative motor");

                    PipeConnection inletB = connection(level, netB.pipePos(), Direction.WEST);
                    helper.assertTrue(inletB != null, "reload fixture pipe inlet must exist");
                    float pressureB = inboundPressure(inletB);
                    helper.assertTrue(pressureB >= 255.99F,
                            "reload fixture must settle at 256 total pressure, got " + pressureB);
                    helper.assertTrue(pumpSpeed(level, netB.pumpPos()) > 1.0F,
                            "reload fixture mechanical pump must be powered");
                })
                // (a) 只在虚空抽水机分支上加一条支管：拓扑变化不得整网 wipe 真实机械泵的压力。
                .thenExecute(() -> {
                    level.setBlockAndUpdate(netA.pipePos(),
                            pipeWith(Direction.WEST, Direction.EAST, Direction.SOUTH));
                    level.setBlockAndUpdate(branchPos, straightPipe(Direction.Axis.X));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(pumpSpeed(level, netA.pumpPos()) > 1.0F,
                            "mechanical pump must stay powered after the topology change");
                    float pressure = maxPressure(level, netA.pipePos());
                    helper.assertTrue(pressure >= 32.0F,
                            "topology change on the intake branch must preserve the mechanical pump's pressure "
                                    + "(>=32F), got " + pressure);
                })
                // (b) 模拟重载：存档 -> 重新读入（fresh tracker loadFromTag）-> 拆掉抽水机。
                .thenExecute(() -> {
                    BlockEntity intake = level.getBlockEntity(netB.intakePos());
                    helper.assertTrue(intake != null, "reload fixture intake BE must exist");
                    CompoundTag saved = intake.saveWithoutMetadata(level.registryAccess());
                    CompoundTag applied = saved.getCompound("DimBlendVoidPipeApplied");
                    helper.assertTrue(!applied.getList("contributions", Tag.TAG_COMPOUND).isEmpty(),
                            "intake NBT must persist its per-face pipe contributions with epochs");
                    intake.loadWithComponents(saved, level.registryAccess());
                    level.setBlockAndUpdate(netB.intakePos(), Blocks.AIR.defaultBlockState());
                    PipeConnection west = connection(level, netB.pipePos(), Direction.WEST);
                    float remaining = west == null ? 0.0F : inboundPressure(west);
                    helper.assertTrue(remaining >= 32.0F,
                            "breaking the reloaded intake must preserve the mechanical pump's pressure (>=32F), got "
                                    + remaining);
                    helper.assertTrue(remaining <= 200.0F,
                            "the reloaded intake must subtract its persisted contribution and leave the pump share, "
                                    + "got " + remaining);
                    helper.assertTrue(maxPressure(level, netB.pipePos()) >= 32.0F,
                            "the mechanical pump's pipe must keep pressure after the reloaded intake is broken");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(pumpSpeed(level, netB.pumpPos()) > 1.0F,
                            "mechanical pump must stay powered after the reloaded intake is broken");
                    float remaining = maxPressure(level, netB.pipePos());
                    helper.assertTrue(remaining >= 32.0F,
                            "mechanical pump pressure must survive after settling (>=32F), got " + remaining);
                    helper.succeed();
                });
    }

    /**
     * 共享管网上的两个虚空抽水机：拆掉其中一个后，释放动作把整网压力清掉，
     * 幸存抽水机下一拍按自己的目标表重新布压（相邻面 256），并继续把脏水送进储罐。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 260)
    public static void voidIntakeBreakOnSharedNetworkLeavesOtherIntakeDelivering(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 46, CHUNK);
        BlockPos intakeA = base;
        BlockPos pipe1 = base.east();
        BlockPos pipe2 = base.east(2);
        BlockPos pipe3 = base.east(3);
        BlockPos intakeB = base.east(4);
        BlockPos tankPos = base.east(2).south();
        registerVoidCleanup(helper, level, 46, CHUNK, intakeA, pipe1, pipe2, pipe3, intakeB, tankPos);
        level.setBlockAndUpdate(intakeA, intake(Direction.EAST));
        level.setBlockAndUpdate(pipe1, straightPipe(Direction.Axis.X));
        level.setBlockAndUpdate(pipe2, pipeWith(Direction.WEST, Direction.EAST, Direction.SOUTH));
        level.setBlockAndUpdate(pipe3, straightPipe(Direction.Axis.X));
        level.setBlockAndUpdate(intakeB, intake(Direction.WEST));
        level.setBlockAndUpdate(tankPos, AllBlocks.FLUID_TANK.get().defaultBlockState());

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection aSide = connection(level, pipe1, Direction.WEST);
                    PipeConnection bSide = connection(level, pipe3, Direction.EAST);
                    helper.assertTrue(aSide != null && inboundPressure(aSide) > 0.0F,
                            "intake A must pressurize its pipe face on the shared network");
                    helper.assertTrue(bSide != null && inboundPressure(bSide) > 0.0F,
                            "intake B must pressurize its pipe face on the shared network");
                })
                .thenExecute(() -> {
                    IFluidHandler tank = tank(level, tankPos);
                    if (tank != null) {
                        tank.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
                    }
                    level.setBlockAndUpdate(intakeB, Blocks.AIR.defaultBlockState());
                    // 同 tick 立刻断言：共享管网上拆掉 B 绝不能把 A 的 256 压力 wipe 成 0。
                    PipeConnection aSideNow = connection(level, pipe1, Direction.WEST);
                    helper.assertTrue(aSideNow != null, "the surviving intake pipe connection must still exist");
                    float immediate = inboundPressure(aSideNow);
                    helper.assertTrue(immediate >= 255.99F && immediate <= MAX_PRESSURE,
                            "breaking intake B must not wipe surviving intake A's pressure, got " + immediate);
                })
                .thenWaitUntil(() -> {
                    PipeConnection aSide = connection(level, pipe1, Direction.WEST);
                    helper.assertTrue(aSide != null, "the surviving intake pipe connection must exist");
                    float inbound = inboundPressure(aSide);
                    helper.assertTrue(inbound >= 255.99F && inbound <= MAX_PRESSURE,
                            "the surviving intake must re-establish 256 pressure, got " + inbound
                                    + " conn=" + aSide);
                    IFluidHandler tank = tank(level, tankPos);
                    helper.assertTrue(tank != null, "the fluid tank must still expose its capability");
                    FluidStack fluid = tank.getFluidInTank(0);
                    helper.assertTrue(fluid.getAmount() > 0 && WaterFluids.dirty(fluid),
                            "the surviving intake must keep delivering dirty water to the tank, got " + fluid);
                })
                .thenExecute(helper::succeed);
    }

    /**
     * 同坐标拆旧管换新管：新管即使与旧管经历同样次数的 wipe，也必须拿到不同的压力纪元；
     * 拆掉虚空抽水机时旧纪元的释放不得减掉新管上的 32F。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 160)
    public static void voidIntakeReplacedPipeAtSamePosDoesNotLoseNewPumpPressure(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        BlockPos base = forceVoidChunk(level, 62, CHUNK);
        BlockPos intakePos = base;
        BlockPos pipePos = base.east();
        registerVoidCleanup(helper, level, 62, CHUNK, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F,
                            "the void intake must pressurize pipe A before the wipe");
                })
                // 旧管 A 经历一次 wipe，抽水机按新纪元重新布压并记录该纪元。
                .thenExecute(() -> {
                    FluidTransportBehaviour pipeA = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipeA != null, "pipe A must exist");
                    pipeA.wipePressure();
                })
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F,
                            "the void intake must re-pressurize pipe A after the wipe");
                })
                .thenExecute(() -> {
                    FluidTransportBehaviour pipeA = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipeA != null, "pipe A must exist");
                    long epochA = ((PipePressureEpochAccess) pipeA).dimblend$pressureEpoch();
                    BlockEntity intakeBe = level.getBlockEntity(intakePos);
                    helper.assertTrue(intakeBe != null, "the void intake BE must exist");
                    CompoundTag intakeTag = intakeBe.saveWithoutMetadata(level.registryAccess());
                    CompoundTag applied = intakeTag.getCompound("DimBlendVoidPipeApplied");
                    long recordedEpoch = Long.MIN_VALUE;
                    for (Tag value : applied.getList("contributions", Tag.TAG_COMPOUND)) {
                        CompoundTag item = (CompoundTag) value;
                        if (item.getInt("x") == pipePos.getX() && item.getInt("y") == pipePos.getY()
                                && item.getInt("z") == pipePos.getZ()
                                && item.getInt("face") == Direction.WEST.get3DDataValue()) {
                            recordedEpoch = item.getLong("epoch");
                        }
                    }
                    helper.assertTrue(recordedEpoch == epochA,
                            "the intake must record pipe A's epoch " + epochA + ", got " + recordedEpoch);

                    // 同坐标拆旧换新：新管 B 与旧管 A 同样经历一次 wipe，然后预埋 32F。
                    level.setBlockAndUpdate(pipePos, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));
                    FluidTransportBehaviour pipeB = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipeB != null, "pipe B must exist at the same position");
                    pipeB.wipePressure();
                    long epochB = ((PipePressureEpochAccess) pipeB).dimblend$pressureEpoch();
                    helper.assertTrue(epochB != epochA,
                            "replaced pipe B must not reuse pipe A's epoch, A=" + epochA + " B=" + epochB);
                    pipeB.addPressure(Direction.WEST, true, 32.0F);

                    // 同 tick 拆掉抽水机：旧纪元贡献不得减掉新管 B 的 32F。
                    level.setBlockAndUpdate(intakePos, Blocks.AIR.defaultBlockState());
                    PipeConnection inletB = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inletB != null, "pipe B west inlet must exist");
                    float remaining = inboundPressure(inletB);
                    helper.assertTrue(Math.abs(remaining - 32.0F) <= 0.01F,
                            "replaced pipe B must keep its 32F pressure, got " + remaining);
                    helper.succeed();
                });
    }

    /**
     * 跨区块延迟释放：抽水机只减自己那 224F，剩余 32F 必须把管道所在区块标脏，
     * 且管道 BE 存档 / 重载（新 BE 的 interfaces 加载前为 null）后 32F 与压力纪元都保留。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 320)
    public static void voidIntakeDelayedReleaseMarksPipeChunkUnsavedAndSurvivesSaveReload(GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        int chunkX = 64;
        int chunkZ = CHUNK;
        forceVoidChunk(level, chunkX, chunkZ);
        level.setChunkForced(chunkX + 1, chunkZ, true);
        level.getChunk(chunkX + 1, chunkZ);
        BlockPos intakePos = new BlockPos(chunkX * 16 + 15, VOID_Y, chunkZ * 16 + 4);
        BlockPos pipePos = new BlockPos((chunkX + 1) * 16, VOID_Y, chunkZ * 16 + 4);
        registerVoidCleanup(helper, level, new int[][] { { chunkX, chunkZ }, { chunkX + 1, chunkZ } },
                new int[][] { { chunkX, chunkZ } }, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        LevelChunk[] pipeChunkRef = new LevelChunk[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F
                                    && inboundPressure(inlet) <= MAX_PRESSURE,
                            "the void intake must pressurize the cross-chunk pipe to 256");
                })
                // 预埋 32F：抽水机只补 224F，变成 256F，同时 tracker 记录 224F 贡献。
                .thenExecute(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the cross-chunk pipe must exist");
                    pipe.wipePressure();
                    pipe.addPressure(Direction.WEST, true, 32.0F);
                })
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F
                                    && inboundPressure(inlet) <= MAX_PRESSURE,
                            "the void intake must top the seeded 32F up to 256");
                })
                .thenExecute(() -> {
                    // 先把管道区块落盘（保存当前 256F 与压力纪元），再把区块标为干净。
                    level.getChunkSource().save(true);
                    LevelChunk pipeChunk = level.getChunkAt(pipePos);
                    pipeChunk.setUnsaved(false);
                    helper.assertTrue(!pipeChunk.isUnsaved(),
                            "the pipe chunk must be clean before the delayed subtraction");
                    pipeChunkRef[0] = pipeChunk;

                    // 出口管道区块降出 FULL：抽水机释放转为待释放表（-224F 延迟执行）。
                    level.getChunkSource().addRegionTicket(PIPE_KEEP_LOADED,
                            new ChunkPos(chunkX, chunkZ), 0, Unit.INSTANCE);
                    level.setChunkForced(chunkX + 1, chunkZ, false);
                    level.setChunkForced(chunkX, chunkZ, false);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) != null,
                            "the intake chunk kept by the region ticket must stay FULL-loaded");
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) == null,
                            "the pipe chunk must drop out of FULL-load");
                    helper.assertTrue(!level.isLoaded(pipePos),
                            "the pipe position must read as not loaded before the delayed release");
                    helper.assertTrue(!pipeChunkRef[0].isUnsaved(),
                            "the pipe chunk must still be clean before the delayed subtraction runs");
                })
                .thenExecute(() -> {
                    // 抽水机在管道区块未加载时释放/拆除 -> 224F 进入持久化待释放表。
                    level.setBlockAndUpdate(intakePos, Blocks.AIR.defaultBlockState());
                    level.setChunkForced(chunkX + 1, chunkZ, true);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) != null,
                            "the pipe chunk must be back at FULL load");
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the pipe must exist again after the chunk returns");
                    PipeConnection inlet = pipe.getConnection(Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must exist again");
                    float remaining = inboundPressure(inlet);
                    helper.assertTrue(Math.abs(remaining - 32.0F) <= 0.01F,
                            "the delayed release must subtract only the void intake's 224F, got " + remaining);
                    helper.assertTrue(level.getChunkAt(pipePos).isUnsaved(),
                            "the delayed subtraction must mark the pipe chunk unsaved so it flushes to disk");
                })
                .thenExecute(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    BlockEntity pipeBe = level.getBlockEntity(pipePos);
                    helper.assertTrue(pipe != null && pipeBe != null, "the pipe BE must exist before saving");
                    long savedEpoch = ((PipePressureEpochAccess) pipe).dimblend$pressureEpoch();
                    helper.assertTrue(savedEpoch != 0L, "the pipe epoch must be a non-zero token");
                    CompoundTag saved = pipeBe.saveWithoutMetadata(level.registryAccess());
                    helper.assertTrue(saved.contains("DimBlendPressureEpoch", Tag.TAG_LONG),
                            "pipe NBT must persist its pressure epoch");
                    helper.assertTrue(saved.getLong("DimBlendPressureEpoch") == savedEpoch,
                            "pipe NBT must persist the current epoch " + savedEpoch);

                    // 同坐标换成全新管道 BE（interfaces 加载前为 null），再重载上面保存的 NBT。
                    level.setBlockAndUpdate(pipePos, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));
                    BlockEntity freshBe = level.getBlockEntity(pipePos);
                    helper.assertTrue(freshBe != null && freshBe != pipeBe,
                            "a brand-new pipe BE must be created at the same position");
                    freshBe.loadWithComponents(saved, level.registryAccess());
                    FluidTransportBehaviour reloaded = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(reloaded != null && reloaded != pipe,
                            "the fresh pipe behaviour must be usable after loading NBT");
                    PipeConnection reloadedInlet = reloaded.getConnection(Direction.WEST);
                    helper.assertTrue(reloadedInlet != null, "the reloaded pipe west inlet must exist");
                    float reloadedPressure = inboundPressure(reloadedInlet);
                    helper.assertTrue(Math.abs(reloadedPressure - 32.0F) <= 0.01F,
                            "reloaded pipe must preserve the 32F pressure, got " + reloadedPressure);
                    long reloadedEpoch = ((PipePressureEpochAccess) reloaded).dimblend$pressureEpoch();
                    helper.assertTrue(reloadedEpoch == savedEpoch,
                            "reloaded pipe must preserve the epoch " + savedEpoch + ", got " + reloadedEpoch);
                    helper.succeed();
                });
    }

    /**
     * R3 复现：虚空抽水机只卸载区块、不拆方块时也必须把压力表释放并标脏抽水机区块；
     * 否则区块干净不落盘，旧 224F 贡献会随存档留下，重载后把管道剩下的 32F 误减掉。
     */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 320)
    public static void voidIntakeUnloadWithoutBreakMarksIntakeChunkUnsavedAndReloadPreservesPump(
            GameTestHelper helper) {
        if (!Boolean.getBoolean("dimblend.test.voidFixture")) {
            helper.succeed();
            return;
        }
        ServerLevel level = voidLevel(helper);
        int chunkX = 66;
        int chunkZ = CHUNK;
        forceVoidChunk(level, chunkX, chunkZ);
        level.setChunkForced(chunkX + 1, chunkZ, true);
        level.getChunk(chunkX + 1, chunkZ);
        BlockPos intakePos = new BlockPos(chunkX * 16 + 15, VOID_Y, chunkZ * 16 + 4);
        BlockPos pipePos = new BlockPos((chunkX + 1) * 16, VOID_Y, chunkZ * 16 + 4);
        registerVoidCleanup(helper, level, new int[][] { { chunkX, chunkZ }, { chunkX + 1, chunkZ } },
                new int[][] { { chunkX + 1, chunkZ } }, intakePos, pipePos);
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, straightPipe(Direction.Axis.X));

        LevelChunk[] intakeChunkRef = new LevelChunk[1];
        BlockEntity[] intakeBeRef = new BlockEntity[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F
                                    && inboundPressure(inlet) <= MAX_PRESSURE,
                            "the void intake must pressurize the cross-chunk pipe to 256");
                })
                // 预埋 32F：抽水机只补 224F，变成 256F，同时 tracker 记录 224F 贡献。
                .thenExecute(() -> {
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the cross-chunk pipe must exist");
                    pipe.wipePressure();
                    pipe.addPressure(Direction.WEST, true, 32.0F);
                })
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null && inboundPressure(inlet) >= 255.99F
                                    && inboundPressure(inlet) <= MAX_PRESSURE,
                            "the void intake must top the seeded 32F up to 256");
                })
                .thenExecute(() -> {
                    BlockEntity intakeBe = level.getBlockEntity(intakePos);
                    helper.assertTrue(intakeBe != null, "the void intake BE must exist");
                    intakeBeRef[0] = intakeBe;
                    LevelChunk intakeChunk = level.getChunkAt(intakePos);
                    intakeChunkRef[0] = intakeChunk;

                    CompoundTag preUnload = intakeBe.saveWithoutMetadata(level.registryAccess());
                    CompoundTag preApplied = preUnload.getCompound("DimBlendVoidPipeApplied");
                    ListTag preContributions = preApplied.getList("contributions", Tag.TAG_COMPOUND);
                    float recordedPressure = -1.0F;
                    int westInwardCount = 0;
                    for (Tag value : preContributions) {
                        CompoundTag item = (CompoundTag) value;
                        if (item.getInt("x") == pipePos.getX() && item.getInt("y") == pipePos.getY()
                                && item.getInt("z") == pipePos.getZ()
                                && item.getInt("face") == Direction.WEST.get3DDataValue()
                                && item.getBoolean("inward")) {
                            recordedPressure = item.getFloat("pressure");
                            westInwardCount++;
                        }
                    }
                    helper.assertTrue(westInwardCount == 1,
                            "the intake must persist exactly one WEST-inward 224F contribution before unload, got "
                                    + preContributions);
                    helper.assertTrue(Math.abs(recordedPressure - 224.0F) <= 0.01F,
                            "the persisted WEST-inward contribution must be the topped-up 224F, got "
                                    + recordedPressure);

                    intakeChunk.setUnsaved(false);
                    helper.assertTrue(!intakeChunk.isUnsaved(),
                            "the intake chunk must be clean before it leaves FULL load");

                    // 只把管道区块保持在 FULL(33)；抽水机区块降到 level 34（getChunkNow == null），
                    // 不拆抽水机，迫使释放只能走掉出 FULL 的路径。
                    level.getChunkSource().addRegionTicket(PIPE_KEEP_LOADED,
                            new ChunkPos(chunkX + 1, chunkZ), 0, Unit.INSTANCE);
                    level.setChunkForced(chunkX, chunkZ, false);
                    level.setChunkForced(chunkX + 1, chunkZ, false);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) == null,
                            "the intake chunk must leave FULL load");
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX + 1, chunkZ) != null,
                            "the pipe chunk kept by the region ticket must stay FULL-loaded");
                    FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
                    helper.assertTrue(pipe != null, "the neighboring pipe chunk must stay loaded");
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the cross-chunk pipe inlet must exist");
                    float inbound = inboundPressure(inlet);
                    helper.assertTrue(Math.abs(inbound - 32.0F) <= 0.01F,
                            "leaving FULL without breaking the intake must subtract only its 224F, got "
                                    + inbound);
                })
                .thenExecute(() -> {
                    helper.assertTrue(intakeChunkRef[0].isUnsaved(),
                            "releasing the intake tracker must mark the intake chunk unsaved");
                    CompoundTag afterUnload = intakeBeRef[0].saveWithoutMetadata(level.registryAccess());
                    CompoundTag appliedAfter = afterUnload.getCompound("DimBlendVoidPipeApplied");
                    helper.assertTrue(appliedAfter.getList("contributions", Tag.TAG_COMPOUND).isEmpty(),
                            "the released intake NBT must not retain the 224F contribution, got " + appliedAfter);

                    // (b) 把释放后的抽水机存档当作非超频抽水机的压力表再释放一次：不得再减 224F。
                    WaterIntakeVoidPipes.PressureTracker savedTracker = new WaterIntakeVoidPipes.PressureTracker();
                    savedTracker.loadFromTag(appliedAfter);
                    helper.assertTrue(!savedTracker.hasApplied(),
                            "the saved intake tracker must be empty so a non-overdrive reload has nothing to release");
                    helper.assertTrue(!WaterIntakeVoidPipes.releasePressure(level, intakePos, savedTracker),
                            "an empty saved tracker must not release anything");
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must still exist after the saved-tracker release");
                    float remaining = inboundPressure(inlet);
                    helper.assertTrue(Math.abs(remaining - 32.0F) <= 0.01F,
                            "releasing the saved intake tracker must keep the pipe at exactly 32F, got " + remaining);

                    // 重新强制加载抽水机区块：重载后的抽水机不得把旧 224F 从 32F 里减掉。
                    level.setChunkForced(chunkX, chunkZ, true);
                    level.getChunk(chunkX, chunkZ);
                    helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) != null,
                            "the intake chunk must be back at FULL load after re-forcing");
                    BlockEntity reloadedBe = level.getBlockEntity(intakePos);
                    helper.assertTrue(reloadedBe != null, "the reloaded intake BE must exist");
                    CompoundTag reloadedSaved = reloadedBe.saveWithoutMetadata(level.registryAccess());
                    helper.assertTrue(reloadedSaved.getCompound("DimBlendVoidPipeApplied")
                                    .getList("contributions", Tag.TAG_COMPOUND).isEmpty(),
                            "the reloaded intake must start with no persisted contribution");
                    PipeConnection reloadedInlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(reloadedInlet != null, "the pipe inlet must exist after reload");
                    float reloadedPressure = inboundPressure(reloadedInlet);
                    helper.assertTrue(Math.abs(reloadedPressure - 32.0F) <= 0.01F,
                            "reloading the intake chunk must not subtract the old 224F from the remaining 32F, got "
                                    + reloadedPressure);
                })
                .thenWaitUntil(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must exist after reload");
                    float inbound = inboundPressure(inlet);
                    helper.assertTrue(inbound >= 255.99F && inbound <= MAX_PRESSURE,
                            "the reloaded void intake must reapply +224F to reach 256, got " + inbound);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    PipeConnection inlet = connection(level, pipePos, Direction.WEST);
                    helper.assertTrue(inlet != null, "the pipe inlet must survive settling");
                    float inbound = inboundPressure(inlet);
                    helper.assertTrue(inbound >= 255.99F && inbound <= MAX_PRESSURE,
                            "reloaded intake steady pressure must be 256, got " + inbound);
                    helper.succeed();
                });
    }

    /** 主世界对照：同样的构型（无轴、无红石）不得超频，储罐必须为空、管道不得有压力。 */
    @GameTest(template = TEMPLATE, templateNamespace = NS, timeoutTicks = 80)
    public static void overworldIntakeWithoutPowerOrRedstoneStaysIdle(GameTestHelper helper) {
        BlockPos intakePos = new BlockPos(1, 1, 1);
        BlockPos pipePos = intakePos.east();
        BlockPos tankPos = pipePos.east();
        helper.setBlock(intakePos, intake(Direction.EAST));
        helper.setBlock(pipePos, straightPipe(Direction.Axis.X));
        helper.setBlock(tankPos, AllBlocks.FLUID_TANK.get().defaultBlockState());
        ServerLevel level = helper.getLevel();
        helper.runAfterDelay(40, () -> {
            BlockPos absTankPos = helper.absolutePos(tankPos);
            IFluidHandler tank = level.getCapability(
                    Capabilities.FluidHandler.BLOCK, absTankPos, Direction.WEST);
            helper.assertTrue(tank != null, "the fluid tank must expose its capability");
            helper.assertTrue(tank.getFluidInTank(0).getAmount() == 0,
                    "an overworld intake without power or redstone must stay idle, got "
                            + tank.getFluidInTank(0));
            FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, helper.absolutePos(pipePos));
            helper.assertTrue(pipe != null, "the fluid pipe must exist");
            pipe.getConnection(Direction.WEST);
            helper.assertTrue(!pipe.hasAnyPressure(),
                    "an unpowered overworld intake must not pressurize the pipe");
            helper.succeed();
        });
    }

    private static ServerLevel voidLevel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().getLevel(VOID_LEVEL);
        helper.assertTrue(level != null, "the void fixture must include voidscape:void");
        return level;
    }

    private static BlockPos forceVoidChunk(ServerLevel level, int chunkX, int chunkZ) {
        level.setChunkForced(chunkX, chunkZ, true);
        level.getChunk(chunkX, chunkZ);
        return new BlockPos(chunkX * 16 + 4, VOID_Y, chunkZ * 16 + 4);
    }

    /**
     * 无论用例成功、失败还是超时，测试结束回调都会清空摆下的方块并撤销强制区块加载，
     * 防止失败的用例把方块/票据留在 voidscape:void 里影响后续用例或并行坐标。
     */
    private static void registerVoidCleanup(GameTestHelper helper, ServerLevel level,
            int chunkX, int chunkZ, BlockPos... positions) {
        registerVoidCleanup(helper, level, new int[][] { { chunkX, chunkZ } }, new int[0][], positions);
    }

    private static void registerVoidCleanup(GameTestHelper helper, ServerLevel level,
            int[][] chunks, BlockPos... positions) {
        registerVoidCleanup(helper, level, chunks, new int[0][], positions);
    }

    private static void registerVoidCleanup(GameTestHelper helper, ServerLevel level,
            int[][] chunks, int[][] regionTicketChunks, BlockPos... positions) {
        helper.testInfo.addListener(new GameTestListener() {
            @Override
            public void testStructureLoaded(GameTestInfo info) {
            }

            @Override
            public void testPassed(GameTestInfo info, GameTestRunner runner) {
                cleanup();
            }

            @Override
            public void testFailed(GameTestInfo info, GameTestRunner runner) {
                cleanup();
            }

            @Override
            public void testAddedForRerun(GameTestInfo info, GameTestInfo rerun, GameTestRunner runner) {
                cleanup();
            }

            private void cleanup() {
                for (int[] chunk : chunks) {
                    level.setChunkForced(chunk[0], chunk[1], false);
                }
                for (int[] ticketChunk : regionTicketChunks) {
                    level.getChunkSource().removeRegionTicket(PIPE_KEEP_LOADED,
                            new ChunkPos(ticketChunk[0], ticketChunk[1]), 0, Unit.INSTANCE);
                }
                for (BlockPos pos : positions) {
                    if (!level.isLoaded(pos)) {
                        // 跨区块卸载用例可能已经把抽水机所在区块卸掉；重载后清块，避免残留方块进存档。
                        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
                    }
                    if (level.isLoaded(pos)) {
                        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        });
    }

    private static void assertBoundedPressure(GameTestHelper helper, ServerLevel level, BlockPos pipePos,
            Direction side, boolean inbound, String label) {
        PipeConnection connection = connection(level, pipePos, side);
        helper.assertTrue(connection != null,
                label + " pipe connection at " + side + " must exist");
        float pressure = inbound ? inboundPressure(connection) : outboundPressure(connection);
        helper.assertTrue(pressure > 0.0F && pressure <= MAX_PRESSURE,
                label + " pipe pressure must stay bounded at 256, got " + pressure);
    }

    private static BlockState intake(Direction outFace) {
        return CreateFireFightingAdd.WATER_INTAKE.get().defaultBlockState()
                .setValue(DirectionalKineticBlock.FACING, outFace.getOpposite());
    }

    private record PumpNetwork(BlockPos intakePos, BlockPos pipePos, BlockPos pumpPos,
            BlockPos cogPos, BlockPos motorPos) { }

    /** 在虚空抽水机出口管（WEST+SOUTH 弯管）南侧挂一台由创造马达驱动的真实机械泵。 */
    private static PumpNetwork placePumpNetwork(ServerLevel level, BlockPos intakePos) {
        BlockPos pipePos = intakePos.east();
        BlockPos pumpPos = pipePos.south();
        BlockPos cogPos = pumpPos.above();
        BlockPos motorPos = cogPos.north();
        level.setBlockAndUpdate(intakePos, intake(Direction.EAST));
        level.setBlockAndUpdate(pipePos, pipeWith(Direction.WEST, Direction.SOUTH));
        level.setBlockAndUpdate(pumpPos, AllBlocks.MECHANICAL_PUMP.get().defaultBlockState()
                .setValue(PumpBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(cogPos, AllBlocks.COGWHEEL.get().defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z));
        level.setBlockAndUpdate(motorPos, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState()
                .setValue(CreativeMotorBlock.FACING, Direction.SOUTH));
        if (level.getBlockEntity(motorPos) instanceof CreativeMotorBlockEntity motor) {
            motor.generatedSpeed.setValue(128);
        }
        return new PumpNetwork(intakePos, pipePos, pumpPos, cogPos, motorPos);
    }

    private static float pumpSpeed(ServerLevel level, BlockPos pumpPos) {
        return level.getBlockEntity(pumpPos) instanceof PumpBlockEntity pump
                ? Math.abs(pump.getSpeed())
                : 0.0F;
    }

    private static float maxPressure(ServerLevel level, BlockPos pipePos) {
        FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
        if (pipe == null) {
            return 0.0F;
        }
        float max = 0.0F;
        for (Direction side : Direction.values()) {
            PipeConnection connection = pipe.getConnection(side);
            if (connection == null) {
                continue;
            }
            max = Math.max(max, Math.max(inboundPressure(connection), outboundPressure(connection)));
        }
        return max;
    }

    private static BlockState straightPipe(Direction.Axis axis) {
        return AllBlocks.FLUID_PIPE.get().getAxisState(axis);
    }

    private static BlockState cornerPipe(Direction first, Direction second) {
        return pipeWith(first, second);
    }

    private static BlockState pipeWith(Direction... sides) {
        BlockState state = AllBlocks.FLUID_PIPE.get().defaultBlockState();
        for (Direction side : sides) {
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), true);
        }
        return state;
    }

    private static IFluidHandler tank(ServerLevel level, BlockPos tankPos) {
        return level.getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.WEST);
    }

    private static PipeConnection connection(ServerLevel level, BlockPos pipePos, Direction side) {
        FluidTransportBehaviour pipe = FluidPropagator.getPipe(level, pipePos);
        return pipe == null ? null : pipe.getConnection(side);
    }

    private static float inboundPressure(PipeConnection connection) {
        return connection.getPressure().get(true);
    }

    private static float outboundPressure(PipeConnection connection) {
        return connection.getPressure().get(false);
    }
}
