package dimblend.experience.gametest;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.create.ItemDrainNetherEvaporation;
import dimblend.experience.compat.create.ItemDrainPipeRefill;
import dimblend.experience.mixin.compat.create.PipeConnectionSableSourceMixin.SourceAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * N6 的 Sable 载具路径（列车开进旋转维度下界带）：分液池组装到子层级后，方块坐标变成
 * plot 坐标，但 {@link ItemDrainNetherEvaporation#isNetherBiome} 会经
 * {@code SableWorldPosition.projectBlock} 投影回世界坐标、再取世界群系；本用例把世界侧
 * 改成下界群系，断言 plot 上的分液池照样蒸发。与 {@code GutterOutletBiomeProjectionGameTests}
 * 同型（结构在旧群系创建、随后世界侧改群系），模板复用 {@code item_drain_refill}。
 *
 * <p>引用 Sable + Create 类，不加 {@code @GameTestHolder}：只由 {@code DimBlend} 在两者
 * 都在场时显式注册。</p>
 *
 * <p><b>区块与票据（2026-12-12）。</b>{@code GameTestServer} 在这个维度没有玩家，普通
 * {@code getChunk} 票据到点就过期：世界区块一卸载，Sable 的
 * {@code SubLevelHoldingChunkMap#moveToUnloaded} 就把子层级收进 holding，后续
 * {@code level.getBlockEntity(plot)} 直接拿到 null。所以两条用例都在组装前用
 * {@link SableTestCleanup} 给“组装点 + 投影出口”所在的区块上强制票据、并给子层级本身挂
 * {@code COMMAND_FORCED} 票据；收尾统一走 {@link SableTestCleanup#run()}（幂等），
 * 成功与失败路径都会释放每一张票据、{@code markRemoved()} 掉子层级、恢复群系覆盖
 * （与 {@code ChassisWorldAnchorGameTests} 同一套模式）。</p>
 */
@PrefixGameTestTemplate(false)
public final class ItemDrainNetherEvaporationSableGameTests {

    private static final String TEMPLATE = "item_drain_refill";
    private static final String NAMESPACE = "dimblend_experience";
    private static final BlockPos DRAIN = new BlockPos(1, 1, 1);
    /** 结构组装/位姿就位后再读写 plot 方块实体。 */
    private static final int SETTLE_TICKS = 5;
    /** 105 tick：默认 1 mB/s 下落 10–11 拍（每两拍 1 mB，合计 5 mB）。 */
    private static final int WAIT_TICKS = 105;
    /** 组装点周围强制加载的区块半径（1 = 3x3 区块，覆盖结构本体与紧邻的投影出口）。 */
    private static final int CHUNK_RADIUS = 1;

    private ItemDrainNetherEvaporationSableGameTests() {
    }

    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 300,
            batch = "item_drain_nether_evap_sable")
    public static void subLevelDrainEvaporatesWhereWorldIsNether(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos world = helper.absolutePos(DRAIN);
        ResourceKey<Biome> previous = GameTestBiomes.keyOf(level.getBiome(world));
        GameTestBiomes.overwrite(level, world, Biomes.NETHER_WASTES);
        SableTestCleanup cleanup = new SableTestCleanup(level);
        // 失败路径也要把群系覆盖恢复：延迟回调不在下面这个 try 的栈里，统一挂到收尾动作上。
        cleanup.onCleanup(() -> GameTestBiomes.overwrite(level, world, previous));
        try {
            cleanup.forceChunksAround(world, CHUNK_RADIUS);
            helper.setBlock(DRAIN, AllBlocks.ITEM_DRAIN.get().defaultBlockState());
            ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, world,
                    BlockPos.betweenClosed(world, world), new BoundingBox3i(world, world));
            cleanup.attach(subLevel);
            helper.assertTrue(subLevel != null, "assembly must succeed");

            delayed(helper, SETTLE_TICKS, cleanup, () -> {
                BlockPos plot = BlockPos.containing(
                        subLevel.logicalPose().transformPositionInverse(Vec3.atCenterOf(world)));
                ItemDrainBlockEntity drain = (ItemDrainBlockEntity) level.getBlockEntity(plot);
                helper.assertTrue(drain != null, "item drain must have moved to plot pos " + plot);
                helper.assertTrue(ItemDrainNetherEvaporation.isNetherBiome(level, plot),
                        "precondition: projected world biome at plot " + plot + " must be nether");

                ItemDrainPipeRefill.openInsertion(drain);
                IFluidHandler handler = level.getCapability(
                        Capabilities.FluidHandler.BLOCK, plot, Direction.DOWN);
                helper.assertTrue(handler != null && handler.getTanks() >= 1,
                        "item drain on the sub-level must expose a DOWN fluid capability");
                int filled = handler.fill(new FluidStack(Fluids.WATER, 1000), IFluidHandler.FluidAction.EXECUTE);
                helper.assertTrue(filled == 1000, "tank must accept 1000 mb water, filled " + filled);

                delayed(helper, WAIT_TICKS, cleanup, () -> {
                    try {
                        int stored = handler.getFluidInTank(0).getAmount();
                        int drained = 1000 - stored;
                        helper.assertTrue(drained >= 4 && drained <= 6,
                                "sub-level water in a nether world biome must evaporate ~5 mb at default 1 mb/s, drained "
                                        + drained);
                        helper.assertTrue(stored > 0,
                                "1000 mb must not be fully drained within " + WAIT_TICKS + " ticks, stored " + stored);
                        helper.succeed();
                    } finally {
                        cleanup.run();
                    }
                });
            });
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
    }

    /**
     * P3：子层级上的 {@code OpenEndedPipe} 不能把“上一次 gather 写进去的世界坐标”当成
     * 缓存放着用。
     *
     * <p>Create 的 {@code removeFluidFromSpace}/{@code provideFluidToSpace}/{@code fill}/
     * {@code drainInner} 首行都是 {@code if (!world.isLoaded(outputPos)) return}，而
     * Sable 的 {@code OpenEndedPipeMixin} 只在 {@code getBlockState} 这一次调用里把
     * {@code outputPos} 改写成<b>世界坐标</b>。子层级移走后那个旧世界坐标所在区块卸载，
     * 于是下一次抽水第一行就早退——即便管子旁边已经换成了新的世界水源。</p>
     *
     * <p>确定性构造：先按正常路径抽一次（此时 Sable 的 gather 会把 {@code outputPos}
     * 写成投影世界坐标），再把 {@code outputPos} 直接写成一段确定未加载的远坐标——这正是
     * “子层级移走 + 旧区块卸载”后字段的取值（不等区块卸载竞态），然后要求它仍能按当前
     * 子层级位姿重新投影并抽到水。</p>
     *
     * <p><b>断言口径：</b>抽完那一拍 Create 的 {@code removeFluidFromSpace(false)} 已经把
     * 水源降成 flow level 14，所以不能紧跟 {@code EXECUTE} 断言 {@code isSource()}；这里只钉
     * {@code getOutputPos()} 等于当前投影位姿（两次抽取各一次），两次之间显式把水源放回去。</p>
     *
     * <p><b>为什么测 UP 面（2026-12-12）。</b>原先测 DOWN 面：把 {@code plot.below()} 投影到
     * 的那块模板实心地板 {@code (1,0,1)} 直接换成水。可组装出来的是一个<b>动态</b>
     * 1 方块 RigidBody，正靠那块地板托着；地板一没，它自己往下掉，两拍后
     * {@code plot.below()} 已经投影到 {@code (1,-1,1)}（模板地板之下的空气）——用例于是
     * 在“水放错格子”的前提下判红。现在地板原样留着（它在子层级外面，不受 plot 坐标影响），
     * 改测同一根竖直管的 UP 开口端：水源放在 {@code plot.above()} 的投影位置，整个流程
     * 在同一拍里跑完，不再给刚体任何位移机会。</p>
     */
    @GameTest(template = TEMPLATE, templateNamespace = NAMESPACE, timeoutTicks = 300,
            batch = "item_drain_pipe_refill_sable")
    public static void subLevelOpenEndReProjectsInsteadOfTrustingCachedOutput(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos world = helper.absolutePos(DRAIN);
        SableTestCleanup cleanup = new SableTestCleanup(level);
        try {
            cleanup.forceChunksAround(world, CHUNK_RADIUS);
            helper.setBlock(DRAIN, AllBlocks.FLUID_PIPE.get()
                    .getAxisState(Direction.Axis.Y));
            ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, world,
                    BlockPos.betweenClosed(world, world), new BoundingBox3i(world, world));
            cleanup.attach(subLevel);
            helper.assertTrue(subLevel != null, "assembly must succeed");

            // 这几拍里组装完成、位姿就位，PipeConnection.manageSource 也把 UP 面归类成
            // OpenEndedPipe；之后一拍都不多等，免得水流动或刚体再挪位。
            delayed(helper, SETTLE_TICKS, cleanup, () -> {
                BlockPos plot = BlockPos.containing(
                        subLevel.logicalPose().transformPositionInverse(Vec3.atCenterOf(world)));
                // 端口正上方在世界侧的落点：这里放水，UP 开口端就该从这里抽。
                BlockPos projected = BlockPos.containing(
                        subLevel.logicalPose().transformPosition(Vec3.atCenterOf(plot.above())));
                // 投影出口所在的区块也要上票据：世界侧一处都不能是“加载中被卸载”的竞态。
                cleanup.forceChunkAt(projected);
                BlockState previousAtProjected = level.getBlockState(projected);
                cleanup.onCleanup(() -> level.setBlockAndUpdate(projected, previousAtProjected));
                helper.assertTrue(level.setBlockAndUpdate(projected, Blocks.WATER.defaultBlockState()),
                        "water source at the projected UP open end must be placed at " + projected);

                try {
                    PipeConnection up = pipeConnection(level, plot, Direction.UP);
                    FlowSource endpoint = up == null ? null
                            : ((SourceAccessor) up).dimblend$getSource().orElse(null);
                    helper.assertTrue(endpoint instanceof OpenEndedPipe,
                            "the sub-level pipe must expose an UP open end");
                    OpenEndedPipe open = (OpenEndedPipe) endpoint;
                    helper.assertTrue(open.getWorld() != null,
                            "the open end must be bound to a world before it can be drained");
                    IFluidHandler handler = open.provideHandler().getCapability();
                    helper.assertTrue(handler != null, "the open end must provide a fluid handler");

                    // 基线：正常位姿下抽得到投影位置的水，且 outputPos 指向那块水（此时已被降成 flow）。
                    FluidStack first = handler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
                    helper.assertTrue(first.getAmount() == 1000,
                            "the sub-level open end must pull the projected world water, got="
                                    + first.getAmount() + ", outputPos=" + open.getOutputPos()
                                    + ", projected=" + projected + ", state=" + level.getBlockState(projected));
                    helper.assertTrue(projected.equals(open.getOutputPos()),
                            "outputPos must be the currently projected open end " + projected
                                    + ", got " + open.getOutputPos());

                    // 重新放回水源（上一次抽取把它降成了流动水），再复现“缓存世界坐标已卸载”
                    helper.assertTrue(level.setBlockAndUpdate(projected, Blocks.WATER.defaultBlockState()),
                            "the water source must be restored at " + projected);
                    BlockPos stale = new BlockPos(29_999_000, 100, 29_999_000);
                    helper.assertTrue(!level.isLoaded(stale), "the stale cached position must not be loaded");
                    writeField(OpenEndedPipe.class, open, "outputPos", stale);

                    FluidStack second = handler.drain(1000, IFluidHandler.FluidAction.EXECUTE);
                    helper.assertTrue(second.getAmount() == 1000,
                            "the open end must re-project the sub-level position instead of trusting the stale cache, got="
                                    + second.getAmount() + ", outputPos=" + open.getOutputPos()
                                    + ", projected=" + projected + ", state=" + level.getBlockState(projected));
                    helper.assertTrue(projected.equals(open.getOutputPos()),
                            "outputPos must be rewritten to the currently projected open end " + projected
                                    + ", got " + open.getOutputPos());
                    helper.succeed();
                } finally {
                    cleanup.run();
                }
            });
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
    }

    /**
     * {@link GameTestHelper#runAfterDelay} 的回调不在外层 try 的栈里：这里统一包一层，
     * 任何异常先收款（释放票据、移除子层级、恢复群系）再抛给 GameTest 框架。
     */
    private static void delayed(GameTestHelper helper, int ticks, SableTestCleanup cleanup, Runnable body) {
        helper.runAfterDelay(ticks, () -> {
            try {
                body.run();
            } catch (RuntimeException | Error e) {
                cleanup.run();
                throw e;
            }
        });
    }

    private static PipeConnection pipeConnection(ServerLevel level, BlockPos abs, Direction side) {
        FluidTransportBehaviour pipe = BlockEntityBehaviour.get(level, abs, FluidTransportBehaviour.TYPE);
        return pipe == null ? null : pipe.getConnection(side);
    }

    private static void writeField(Class<?> declaringClass, Object instance, String name, Object value) {
        try {
            Field field = declaringClass.getDeclaredField(name);
            field.setAccessible(true);
            field.set(instance, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot write " + declaringClass.getSimpleName() + "." + name, e);
        }
    }

    /**
     * 一条 Sable 用例的全部收尾：世界区块强制票据、子层级 {@code COMMAND_FORCED} 票据、
     * 子层级本体、以及调用方挂上来的恢复动作（群系覆盖等）。
     *
     * <p>{@link #run()} 幂等：成功路径在 {@code finally} 里调一次，任何失败路径由
     * {@link #delayed} 或外层 catch 再调一次，重复调用只执行第一遍。</p>
     */
    private static final class SableTestCleanup {

        private final ServerLevel level;
        /** 本用例真正“从无到有”强制成功的世界区块（{@link ChunkPos#asLong} 打包，去重）。 */
        private final Set<Long> forcedChunks = new LinkedHashSet<>();
        private final List<Runnable> restores = new ArrayList<>();
        private ServerSubLevel subLevel;
        private boolean ran;

        private SableTestCleanup(ServerLevel level) {
            this.level = level;
        }

        /** 强制加载 {@code pos} 周围 {@code radius} 个区块（含自身），并同步 {@code getChunk} 真正拉起来。 */
        private void forceChunksAround(BlockPos pos, int radius) {
            int centerX = pos.getX() >> 4;
            int centerZ = pos.getZ() >> 4;
            for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
                for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                    forceChunk(cx, cz);
                }
            }
        }

        /** 强制加载 {@code pos} 所在那一个区块。 */
        private void forceChunkAt(BlockPos pos) {
            forceChunk(pos.getX() >> 4, pos.getZ() >> 4);
        }

        private void forceChunk(int cx, int cz) {
            long packed = ChunkPos.asLong(cx, cz);
            if (forcedChunks.contains(packed)) {
                return;
            }
            // 只有“这次真把区块从未强制变成强制”才记账：本用例开始前就被别人（别的用例、
            // 运维命令）强制过的区块，收尾时绝不能替它解票。重复调用因此也是幂等的。
            if (level.setChunkForced(cx, cz, true)) {
                forcedChunks.add(packed);
            }
            // 记账与否都要把区块拉起来：票据管的是“别被卸”，getChunk 管的是“现在就加载”。
            level.getChunk(cx, cz);
        }

        /**
         * 认领子层级：挂一张 {@code COMMAND_FORCED} 强制票据，保证 105+ tick 的等待里它不会被
         * 收进 holding（GameTestServer 在这个维度没有玩家）。组装失败时传 null，什么都不做。
         */
        private void attach(ServerSubLevel assembled) {
            this.subLevel = assembled;
            if (assembled == null) {
                return;
            }
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container != null) {
                container.addForceLoadTicket(assembled, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
            }
        }

        /** 登记一条恢复动作（逆序执行）。 */
        private void onCleanup(Runnable restore) {
            restores.add(restore);
        }

        private void run() {
            if (ran) {
                return;
            }
            ran = true;
            for (int i = restores.size() - 1; i >= 0; i--) {
                try {
                    restores.get(i).run();
                } catch (RuntimeException ignored) {
                    // 恢复失败不该把断言结果盖掉：能恢复多少算多少。
                }
            }
            if (subLevel != null) {
                ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
                if (container != null) {
                    try {
                        container.removeForceLoadTicket(
                                subLevel, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
                    } catch (RuntimeException ignored) {
                        // 子层级已被别的路径移除时票据表里可能已经没有了。
                    }
                }
                try {
                    subLevel.markRemoved();
                } catch (RuntimeException ignored) {
                    // 同上：移除竞态不影响用例结论。
                }
            }
            for (long packed : forcedChunks) {
                level.setChunkForced(ChunkPos.getX(packed), ChunkPos.getZ(packed), false);
            }
            forcedChunks.clear();
        }
    }
}
