package dimblend.experience.gametest;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.create.ItemDrainPipeRefill;
import dimblend.experience.compat.create.conduit.TrainConduitAccess;
import dimblend.experience.compat.create.conduit.TrainConduitRules;
import dimblend.experience.compat.create.conduit.TrainConduitStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * 车载潮涌核心（Item 15）的端到端验证：地面核心保持原版 → 组装进 Sable 子层级后
 * 转为车载模式 → <b>判定顺序</b>（缺分液池 NO_DRAIN → 装池后内圈被挡 OBSTRUCTED →
 * 清障后缺水 NO_WATER → 注水 ACTIVE）→ 整付 10 mB、给全维度玩家上 {@code CONDUIT_POWER}
 * → 拆掉一格框架立刻掉出 ACTIVE。
 *
 * <p>模板 {@code train_conduit} 是 7×7×7 全空气（见 {@code build/tmp-research/gen_empty_template.py}），
 * 框架铺在模板中心 ±2，分液池在核心正下方。水在组装后从 plot 侧注入：Sable 移动方块实体
 * 时会重建 BE 实例，组装前灌的水与「允许注水」开关都不会跟着走。</p>
 *
 * <p>顺序段是<b>实机路径</b>而不是 {@code resolve} 的重复：这里拆掉/装回的是真正的分液池方块
 * 实体，验证 {@code evaluate} 的短路的每一步都读到世界里的真实状态。装回分液池后要重新
 * {@code openInsertion} 并重新取 fluid capability（旧 BE 已随方块移除）。</p>
 */
@PrefixGameTestTemplate(false)
public final class TrainConduitGameTests {

    private static final String TEMPLATE = "train_conduit";
    private static final String NAMESPACE = "dimblend_experience";
    /** 模板中心（7×7×7 的 (3,3,3)）。 */
    private static final BlockPos CONDUIT = new BlockPos(3, 3, 3);
    /** 组装/位姿就位后再读写 plot 方块实体。 */
    private static final int SETTLE_TICKS = 5;
    /** 一次激活只扣 10 mB；等 10 tick 时还没到第二次续费（周期 20）。 */
    private static final int CHARGE_WAIT_TICKS = 10;
    /** 改一格方块后给服务端一次反应：核心状态机与原版 tick 都在 {@code ServerLevel#tick} 里。 */
    private static final int REACT_WAIT_TICKS = 3;
    private static final int WATER_MB = 200;
    private static final int TIMEOUT_TICKS = 400;

    private TrainConduitGameTests() {
    }

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = TIMEOUT_TICKS,
            batch = "e5c_train_conduit")
    public static void assembledConduitChargesTheDrainAndBuffsEveryone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos world = helper.absolutePos(CONDUIT);

        // 先在世界上铺好原版结构：地面核心必须 100% 走原版分支。
        helper.setBlock(CONDUIT.below(), AllBlocks.ITEM_DRAIN.get().defaultBlockState());
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos offset : TrainConduitRules.FRAME_OFFSETS) {
            BlockPos frame = CONDUIT.offset(offset);
            helper.setBlock(frame, Blocks.PRISMARINE.defaultBlockState());
            cells.add(helper.absolutePos(frame));
        }
        cells.add(world);
        cells.add(world.below());
        // cells 只描述"要搬哪些格"，不会凭空生成方块：核心本体必须真的放下去，
        // 否则组装后 plot 里那一格仍是空气，没有 ConduitBlockEntity 可激活。
        helper.setBlock(CONDUIT, Blocks.CONDUIT.defaultBlockState());
        helper.assertTrue(!TrainConduitRules.isTrainMode(level, world),
                "a conduit standing in the world must not be treated as a train conduit");

        ServerPlayer rider = GameTestPlayers.spawn(helper, GameType.SURVIVAL, Vec3.atCenterOf(world.above(2)));
        // 替身没有客户端连接；Sable 的 SubLevelTrackingSystem 每 tick 都会对
        // level.players() 里每个玩家走 player.connection.send(...)，缺连接直接 NPE。
        attachNoOpConnection(rider);
        List<ServerPlayer> spawned = new ArrayList<>();
        spawned.add(rider);
        // 超时兜底：框架到 timeoutTicks 才判超时并且不再 tick 本用例，提前 20 tick 撤人。
        helper.runAfterDelay(TIMEOUT_TICKS - 20, () -> GameTestPlayers.removeAll(helper, spawned));

        guarded(helper, spawned, () -> {
            BlockPos min = helper.absolutePos(CONDUIT.offset(-2, -2, -2));
            BlockPos max = helper.absolutePos(CONDUIT.offset(2, 2, 2));
            ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, world, cells,
                    new BoundingBox3i(min, max));
            helper.assertTrue(subLevel != null, "the 5x5 frame must assemble into a Sable sub-level");

            helper.runAfterDelay(SETTLE_TICKS, () -> guarded(helper, spawned, () -> {
                BlockPos plot = BlockPos.containing(
                        subLevel.logicalPose().transformPositionInverse(Vec3.atCenterOf(world)));
                helper.assertTrue(TrainConduitRules.isTrainMode(level, plot),
                        "the assembled conduit at plot " + plot + " must switch to train mode");
                BlockPos plotDrain = plot.below();
                TrainConduitAccess access = (TrainConduitAccess) level.getBlockEntity(plot);
                helper.assertTrue(access != null, "assembled conduit must exist at plot " + plot);

                // 1) 框架满 + 正下方不是分液池 + 内圈有异物：顺序要求先报 NO_DRAIN（先修池子）。
                //    没有分液池也没法谈水位，所以这一格先拿掉；异物放在内部 (1,0,0)。
                level.setBlockAndUpdate(plotDrain, Blocks.AIR.defaultBlockState());
                BlockPos obstruction = plot.offset(1, 0, 0);
                level.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
                helper.runAfterDelay(REACT_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                    helper.assertTrue(access.dimblend$trainStatus() == TrainConduitStatus.NO_DRAIN,
                            "a missing item drain must outrank the blocked interior, got "
                                    + access.dimblend$trainStatus());

                    // 2) 装回分液池：池子这一关过了，内圈仍被挡 → OBSTRUCTED。
                    level.setBlockAndUpdate(plotDrain, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
                    ItemDrainBlockEntity drain = (ItemDrainBlockEntity) level.getBlockEntity(plotDrain);
                    helper.assertTrue(drain != null, "re-placed item drain must exist at " + plotDrain);
                    helper.runAfterDelay(REACT_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                        helper.assertTrue(access.dimblend$trainStatus() == TrainConduitStatus.OBSTRUCTED,
                                "a blocked interior must report OBSTRUCTED once the drain is back, got "
                                        + access.dimblend$trainStatus());

                        // 3) 清掉异物：最后一关才是水 → NO_WATER。
                        level.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
                        helper.runAfterDelay(REACT_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                            helper.assertTrue(access.dimblend$trainStatus() == TrainConduitStatus.NO_WATER,
                                    "an empty drain must report NO_WATER, got " + access.dimblend$trainStatus());

                            // 分液池默认 forbidInsertion（管道注水由 ItemDrainPipeRefill 每次开关），
                            // 这里显式开一次再灌水；抽取一直是允许的，payWater 不需要开。
                            ItemDrainPipeRefill.openInsertion(drain);
                            IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, plotDrain, Direction.DOWN);
                            helper.assertTrue(handler != null, "sub-level drain must expose a fluid handler");
                            int filled = handler.fill(filteredWater(WATER_MB), IFluidHandler.FluidAction.EXECUTE);
                            helper.assertTrue(filled == WATER_MB, "drain must accept " + WATER_MB + " mb, got " + filled);

                            // 4) 注水后跑通水费与 buff。
                            helper.runAfterDelay(CHARGE_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                                helper.assertTrue(access.dimblend$trainStatus() == TrainConduitStatus.ACTIVE,
                                        "status after one charge must be ACTIVE, got " + access.dimblend$trainStatus());
                                helper.assertTrue(access.dimblend$trainActive(), "authoritative active flag must be true");

                                int stored = handler.getFluidInTank(0).getAmount();
                                helper.assertTrue(stored == WATER_MB - TrainConduitRules.WATER_COST_MB,
                                        "exactly one 10 mb charge must be paid, stored=" + stored);
                                helper.assertTrue(rider.hasEffect(MobEffects.CONDUIT_POWER),
                                        "every non-spectator player in the level gets CONDUIT_POWER (no distance gate)");

                                // 5) 拆一格框架 → 立即掉出 ACTIVE。
                                BlockPos brokenFrame = plot.offset(TrainConduitRules.FRAME_OFFSETS.get(0));
                                level.setBlockAndUpdate(brokenFrame, Blocks.AIR.defaultBlockState());
                                helper.runAfterDelay(REACT_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                                    helper.assertTrue(access.dimblend$trainStatus() == TrainConduitStatus.NO_FRAME,
                                            "a broken frame must fall to NO_FRAME, got " + access.dimblend$trainStatus());
                                    helper.assertTrue(!access.dimblend$trainActive(), "broken frame must clear the active flag");
                                    GameTestPlayers.removeAll(helper, spawned);
                                    helper.succeed();
                                }));
                            }));
                        }));
                    }));
                }));
            }));
        });
    }

    /**
     * 断言失败只会把用例标红并停止 tick，后续清理语句不会执行；这里先撤人再抛回，
     * 免得失败/异常路径把无连接替身留在 {@code level.players()} 里。
     */
    private static void guarded(GameTestHelper helper, List<ServerPlayer> spawned, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException failure) {
            GameTestPlayers.removeAll(helper, spawned);
            throw failure;
        }
    }

    /**
     * 替身没有客户端连接；{@code ServerGamePacketListenerImpl} 的构造器会自动写回
     * {@code player.connection}，覆写 {@code send} 丢弃一切数据包，避免 Sable 的
     * {@code SubLevelTrackingSystem} 向无客户端玩家发包时 NPE 或撞上未协商通道检查。
     */
    private static void attachNoOpConnection(ServerPlayer player) {
        new ServerGamePacketListenerImpl(player.serverLevel().getServer(),
                new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet) {
            }
        };
    }
    private static FluidStack filteredWater(int amount) {
        FluidStack water = new FluidStack(Fluids.WATER, amount);
        dimblend.experience.compat.water.WaterFluids.stamp(water, 1);
        return water;
    }

}
