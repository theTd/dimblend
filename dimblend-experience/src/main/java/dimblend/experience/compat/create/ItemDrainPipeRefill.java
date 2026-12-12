package dimblend.experience.compat.create;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.content.fluids.FlowSource;
import com.simibubi.create.content.fluids.FluidPropagator;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.OpenEndedPipe;
import com.simibubi.create.content.fluids.PipeConnection;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;

import dimblend.experience.Config;
import dimblend.experience.mixin.compat.create.PipeConnectionSableSourceMixin.SourceAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * 分液池管道补水（全局功能不限维度；保湿见 {@link ItemDrainIrrigation}，催熟见
 * {@link ItemDrainGrowthBoost}）：允许流体管道/泵向分液池内注水。
 *
 * <p>原版口径（Create 6.0.x {@code ItemDrainBlockEntity}，源码与 jar 字节码核验）：
 * 内置水箱 behaviour 注册为 {@code allowExtraction().forbidInsertion()}——管道只能
 * 抽不能灌（{@code InternalFluidHandler.fill} 首行检查 {@code insertionAllowed}）；
 * 且 {@code registerCapabilities} 对 {@code UP} 面返回 null——正上方接管道没有流体
 * 接口。本功能在开关开启时放开这两点，关闭即恢复原版行为：</p>
 *
 * <ol>
 * <li><b>注水门</b>：每 tick 双向置位（见 {@code ItemDrainPipeRefillMixin}）——开关开
 * → 置回允许，开关关 → 置回禁止（原版常态），配置热切换两向都在下一拍生效，不依赖
 * 方块重建/区块重载。不采用“建时改一次标志”的原因：{@code ItemDrainBlockEntity.
 * continueProcessing()} 每次倒空流体物品后都会 {@code forbidInsertion()} 复位，
 * 一次性放开会被物品加工悄悄关回；逐 tick 双向置位对任何标志漂移都自愈。
 * 已知 1-tick 窗口：正在加工流体物品的当拍，物品排空收尾的 {@code forbidInsertion}
 * 发生在同一 {@code tick()} 内、本头置位注入之后——加工期间每拍收尾关闭、下一拍自愈，
 * 同拍里晚于分液池 tick 的管道传输会空一拍；无物品加工的灌溉补水水箱不存在此窗口。</li>
 * <li><b>UP 面接口</b>：向 NeoForge 追加注册一个仅 {@code UP} 面生效的
 * {@code FluidHandler} provider。{@code BlockCapability} 查询是“首个非 null 生效、
 * null 落穿”语义（{@code RegisterCapabilitiesEvent} 允许多 provider 同注册），
 * 追加注册对 Create 自己的 provider 及注册顺序均无影响。返回的 handler 是水箱
 * behaviour 的公开 capability，与侧面/底面同一实例，抽取与注水门控完全一致。
 * 已知限制：配置热切换不主动调用 {@code Level.invalidateCapabilities}，用
 * {@code BlockCapabilityCache} 缓存“UP 面接口存在性”的第三方消费者可能滞留至
 * 方块更新/重载；注水门控在 handler 内逐次判标志，滞留缓存下 fill 仍会被拒。</li>
 * </ol>
 *
 * <p><b>管口滞留自愈</b>（{@link #recoverStaleEndpoints}）：Create 的管口分类与压力
 * 分发是“方块变化时一次性结算”的，不随邻居能力出现自动重算。池子还有空位时每 20 tick
 * 扫一遍它六个面，命中下面两种坏态就各修一次（账本见
 * {@link DrainEndpointRecovery}）：</p>
 *
 * <ul>
 * <li><b>分类滞留</b>：管口仍记作 {@link OpenEndedPipe}（旧开放端）或
 * {@link FlowSource.Blocked}（旧实心邻居），而池子这一面已经暴露流体接口。
 * {@code determineSource} 只在 {@code source} 为空时跑，所以要
 * {@link FluidPropagator#propagateChangedPipe} 清压力逼它重新分类。</li>
 * <li><b>零外压</b>：管口已认成分液池（{@code FlowSource.FluidHandler}）、池子有空位，
 * 但这一面的外向压力是 0——泵分发压力时这条分支还是死方块，之后补上分液池却没有
 * 触发 {@code updatePipesOnSide}。清压力重分发一次（{@code propagateChangedPipe}）。</li>
 * </ul>
 *
 * <p>两种修复都只在“状态真的变了”时动手：令牌是造成该状态的 Create 对象
 * （{@code FlowSource} / {@code PipeConnection}）的弱引用，同一状态只修一次；面恢复
 * 正常（无管道 / 无接口 / 有外压 / 有外向流）时清账。泵断电、压力一直为 0 时连接对象
 * 不变，因此只触发一次，不会每 20 tick 刷 {@code propagateChangedPipe}。泵的抽吸侧
 * （{@code comparePressure() < 0}）一律不修：那是“从池子里抽水”的方向。</p>
 *
 * <p>第三种坏态（网络焊死旧 {@code FlowSource}）不在本类修：它需要改
 * {@code PipeConnection} 的私有字段，见 {@code PipeConnectionSourceRebindMixin}。</p>
 *
 * <p>调用方：mixin 每 tick 调 {@link #openInsertion}/{@link #closeInsertion}，
 * 开关开启时顺带调 {@link #recoverStaleEndpoints}；{@link #registerCapabilities} 由
 * {@code DimBlend} 在 Create 在场时挂到 mod 总线。</p>
 */
public final class ItemDrainPipeRefill {

    private static final int RECOVERY_INTERVAL_TICKS = 20;
    /** 六面全扫：含 DOWN（池子下方接管）。 */
    private static final Direction[] INTAKE_FACES = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN
    };

    /** 置回“允许注水”（调用方保证：服务端、开关已开；逐 tick 幂等）。 */
    public static void openInsertion(ItemDrainBlockEntity be) {
        SmartFluidTankBehaviour tank = tankOf(be);
        if (tank != null) {
            tank.allowInsertion();
        }
    }

    /** 置回“禁止注水”（调用方保证：服务端、开关已关）= 原版常态；与 {@link #openInsertion} 构成双向自愈。 */
    public static void closeInsertion(ItemDrainBlockEntity be) {
        SmartFluidTankBehaviour tank = tankOf(be);
        if (tank != null) {
            tank.forbidInsertion();
        }
    }

    /**
     * 追加注册 UP 面流体接口。开关关闭、配置未加载（客户端未同步等，{@code Value#get()}
     * 会抛 ISE）、非 UP 面、或查不到水箱 behaviour 时返回 null，落穿给 Create 自己的
     * 注册结果（即原版：UP 面无接口、其余面原门控）。
     *
     * <p>各群系的 UP 面都只受补水开关控制。</p>
     */
    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                AllBlockEntityTypes.ITEM_DRAIN.get(),
                (be, context) -> {
                    if (context != Direction.UP || !Config.isLoaded() || !Config.ITEM_DRAIN_PIPE_REFILL.get()) {
                        return null;
                    }
                    SmartFluidTankBehaviour tank = tankOf(be);
                    return tank == null ? null : tank.getCapability();
                });
    }

    /**
     * 调用方已开启注水。每 20 tick 检查一遍池子六个面，按两种坏态各修一次（说明见类注释）。
     * 池子满了就整轮跳过——满池没有“还能补进来”的概念，健康满池/等压待灌不会产生任何动作。
     */
    public static RecoveryState recoverStaleEndpoints(ServerLevel level, ItemDrainBlockEntity drain,
            RecoveryState recovery) {
        BlockPos drainPos = drain.getBlockPos();
        if ((level.getGameTime() + drainPos.getX() + drainPos.getY() + drainPos.getZ()) % RECOVERY_INTERVAL_TICKS != 0) {
            return recovery;
        }
        IFluidHandler tank = localTank(drain);
        if (tank == null || tank.getTanks() < 1 || tank.getFluidInTank(0).getAmount() >= tank.getTankCapacity(0)) {
            return recovery;
        }
        if (recovery == null) {
            recovery = new RecoveryState();
        }
        recovery.prune();

        for (Direction face : INTAKE_FACES) {
            BlockPos pipePos = drainPos.relative(face);
            FluidTransportBehaviour pipe = pipeAt(level, pipePos);
            if (pipe == null || pipe.interfaces == null) {
                recovery.forget(face);
                continue;
            }
            PipeConnection connection = pipe.interfaces.get(face.getOpposite());
            if (connection == null) {
                recovery.forget(face);
                continue;
            }
            // The pump's suction side is "water leaves the drain": never a refill stall. No fluid
            // capability on this face means the drain is not a target from this side at all.
            if (connection.comparePressure() < 0
                    || level.getCapability(Capabilities.FluidHandler.BLOCK, drainPos, face) == null) {
                recovery.forget(face);
                continue;
            }
            FlowSource source = ((SourceAccessor) connection).dimblend$getSource().orElse(null);
            if (source == null) {
                recovery.forget(face);
                continue;
            }

            if (isStaleTerminal(source)) {
                // The face still carries an old open-end / solid-neighbour classification.
                recovery.forget(face, DrainEndpointRecovery.Action.REPRESSURIZE);
                if (recovery.claim(face, source)) {
                    FluidPropagator.propagateChangedPipe(level, pipePos, level.getBlockState(pipePos));
                }
                continue;
            }
            if (!(source instanceof FlowSource.FluidHandler)) {
                // OtherPipe / unknown: nothing this drain can repair from.
                recovery.forget(face);
                continue;
            }
            if (!connection.provideOutboundFlow().isEmpty() || connection.getPressure().getSecond() > 0f) {
                // A complete outbound flow or outward pressure means Create already routed this face.
                recovery.forget(face);
                continue;
            }
            // Classified as the drain, room available, yet this face never received outward pressure.
            if (recovery.claim(face, DrainEndpointRecovery.Action.REPRESSURIZE, connection)) {
                FluidPropagator.propagateChangedPipe(level, pipePos, level.getBlockState(pipePos));
            }
        }
        return recovery;
    }

    private static boolean isStaleTerminal(FlowSource source) {
        return source instanceof OpenEndedPipe || source instanceof FlowSource.Blocked;
    }

    private static FluidTransportBehaviour pipeAt(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return null;
        }
        BlockEntity entity = chunk.getBlockEntities().get(pos);
        if (!(entity instanceof SmartBlockEntity pipeEntity) || pipeEntity.isRemoved()) {
            return null;
        }
        return pipeEntity.getBehaviour(FluidTransportBehaviour.TYPE);
    }

    /** One ledger per drain BE. Weak references retain the history only while Create retains those endpoints. */
    public static final class RecoveryState {

        private static final int MAX_TRACKED_FAULTS = 64;

        private final List<Attempt> attempts = new ArrayList<>();
        private final DrainEndpointRecovery faults = new DrainEndpointRecovery();

        boolean claim(Direction face, FlowSource source) {
            if (!isStaleTerminal(source)) {
                return false;
            }
            attempts.removeIf(attempt -> attempt.source().get() == null);
            if (attempts.size() >= MAX_TRACKED_FAULTS) {
                attempts.remove(0);
            }
            for (Attempt attempt : attempts) {
                if (attempt.face() == face && attempt.source().get() == source) {
                    return false;
                }
            }
            attempts.add(new Attempt(face, new WeakReference<>(source)));
            return true;
        }

        boolean claim(Direction face, DrainEndpointRecovery.Action action, Object token) {
            return faults.claim(face, action, token);
        }

        void forget(Direction face, DrainEndpointRecovery.Action action) {
            faults.forget(face, action);
        }

        /** 该面完全恢复：分类账与自愈账一起清。 */
        void forget(Direction face) {
            attempts.removeIf(attempt -> attempt.face() == face);
            faults.forget(face);
        }

        void prune() {
            attempts.removeIf(attempt -> attempt.source().get() == null);
            faults.prune();
        }

        private record Attempt(Direction face, WeakReference<FlowSource> source) {
        }
    }

    /** 分液池的水箱（Create 公开 API {@code SmartBlockEntity#getBehaviour}）。 */
    static IFluidHandler localTank(ItemDrainBlockEntity drain) {
        SmartFluidTankBehaviour tank = tankOf(drain);
        return tank == null ? null : tank.getPrimaryHandler();
    }

    private static SmartFluidTankBehaviour tankOf(ItemDrainBlockEntity be) {
        return be.getBehaviour(SmartFluidTankBehaviour.TYPE);
    }

    private ItemDrainPipeRefill() {
    }
}
