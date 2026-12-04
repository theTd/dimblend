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
 * 转为车载模式 → 整付 10 mB 激活、给全维度玩家上 {@code CONDUIT_POWER} → 拆掉一格
 * 框架立刻掉出 ACTIVE。
 *
 * <p>模板 {@code train_conduit} 是 7×7×7 全空气（见 {@code build/tmp-research/gen_empty_template.py}），
 * 框架铺在模板中心 ±2，分液池在核心正下方。水在组装后从 plot 侧注入：Sable 移动方块实体
 * 时会重建 BE 实例，组装前灌的水与「允许注水」开关都不会跟着走。</p>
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
    /** 拆框架后给原版一次 tick 反应。 */
    private static final int BREAK_WAIT_TICKS = 3;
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
                ItemDrainBlockEntity drain = (ItemDrainBlockEntity) level.getBlockEntity(plotDrain);
                helper.assertTrue(drain != null, "item drain must have moved to " + plotDrain);

                // 分液池默认 forbidInsertion（管道注水由 ItemDrainPipeRefill 每次开关），
                // 这里显式开一次再灌水；抽取一直是允许的，payWater 不需要开。
                ItemDrainPipeRefill.openInsertion(drain);
                IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, plotDrain, Direction.DOWN);
                helper.assertTrue(handler != null, "sub-level drain must expose a fluid handler");
                int filled = handler.fill(new FluidStack(Fluids.WATER, WATER_MB), IFluidHandler.FluidAction.EXECUTE);
                helper.assertTrue(filled == WATER_MB, "drain must accept " + WATER_MB + " mb, got " + filled);

                helper.runAfterDelay(CHARGE_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                    TrainConduitAccess access = (TrainConduitAccess) level.getBlockEntity(plot);
                    helper.assertTrue(access.dimblend$trainStatus() == TrainConduitStatus.ACTIVE,
                            "status after one charge must be ACTIVE, got " + access.dimblend$trainStatus());
                    helper.assertTrue(access.dimblend$trainActive(), "authoritative active flag must be true");

                    int stored = handler.getFluidInTank(0).getAmount();
                    helper.assertTrue(stored == WATER_MB - TrainConduitRules.WATER_COST_MB,
                            "exactly one 10 mb charge must be paid, stored=" + stored);
                    helper.assertTrue(rider.hasEffect(MobEffects.CONDUIT_POWER),
                            "every non-spectator player in the level gets CONDUIT_POWER (no distance gate)");

                    BlockPos brokenFrame = plot.offset(TrainConduitRules.FRAME_OFFSETS.get(0));
                    level.setBlockAndUpdate(brokenFrame, Blocks.AIR.defaultBlockState());
                    helper.runAfterDelay(BREAK_WAIT_TICKS, () -> guarded(helper, spawned, () -> {
                        TrainConduitAccess after = (TrainConduitAccess) level.getBlockEntity(plot);
                        helper.assertTrue(after.dimblend$trainStatus() == TrainConduitStatus.NO_FRAME,
                                "a broken frame must fall to NO_FRAME, got " + after.dimblend$trainStatus());
                        helper.assertTrue(!after.dimblend$trainActive(), "broken frame must clear the active flag");
                        GameTestPlayers.removeAll(helper, spawned);
                        helper.succeed();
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
}
