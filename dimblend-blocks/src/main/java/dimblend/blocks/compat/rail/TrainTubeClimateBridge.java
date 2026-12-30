package dimblend.blocks.compat.rail;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * {@code dimblend-blocks} 与 {@code dimblend-experience}（Cold Sweat 兼容层）之间的无耦合桥接。
 *
 * <p>{@code dimblend-blocks} 不编译依赖 Cold Sweat：所有锅炉/冷冻盒判定、扩散阻挡查询与出风口温控扩散
 * 由 {@code dimblend-experience} 在检测到 {@code cold_sweat} 在场时注入 {@link Provider}，客户端出风口粒子
 * 由客户端回调注入。未注册时整套温控路径安全空转（返回 {@link TrainTubeClimateMode#NONE}）。</p>
 */
public final class TrainTubeClimateBridge {

    public interface Provider {
        /**
         * 检查位于 {@code pumpPos}、朝向 {@code pumpFacing}（出气端接管道、吸气端接 {@code machinePos}）的高压水泵，
         * 其背对的 {@code machinePos} 是否为正在工作且已启用泵驱模式的锅炉或冷冻盒。
         *
         * @return {@link TrainTubeClimateMode#HOT}、{@link TrainTubeClimateMode#COLD} 或 {@link TrainTubeClimateMode#NONE}
         */
        TrainTubeClimateMode inspectPumpSource(ServerLevel level, BlockPos machinePos, BlockPos pumpPos,
                Direction pumpFacing, float absRpm);

        /**
         * 出风口紧邻格 {@code outletAirPos} 是否阻挡空气扩散（委托 Cold Sweat {@code WorldHelper.isSpreadBlocked}）。
         */
        boolean isOutletBlocked(ServerLevel level, BlockPos outletAirPos, BlockState outletAirState,
                Direction fromDir, Direction outletFace);

        /**
         * 出风口所在车厢当前是否有活跃（存活、非旁观、未坐在 Create 坐垫上挂机）的玩家；
         * 车上没人或全员坐在坐垫上时返回 {@code false}，该出风口不出风且不占耗燃份额。
         */
        default boolean isVentOccupied(ServerLevel level, BlockPos smokestackPos) {
            return true;
        }

        /**
         * 每次服务端完成某维度的管道温控求值后发布全量快照：当前正在排放的所有出风口，
         * 以及每台锅炉/冷冻盒当前实际驱动的出风口份额（供燃料消耗策略使用）。
         */
        void publishLevelSnapshot(ServerLevel level, List<TrainTubeActiveVent> activeVents,
                Map<BlockPos, Integer> machineServedVents);

        /** 维度卸载或停服时清空对应缓存。 */
        void clearLevel(@Nullable ServerLevel level);
    }

    private static final Provider NOOP_PROVIDER = new Provider() {
        @Override
        public TrainTubeClimateMode inspectPumpSource(ServerLevel level, BlockPos machinePos, BlockPos pumpPos,
                Direction pumpFacing, float absRpm) {
            return TrainTubeClimateMode.NONE;
        }

        @Override
        public boolean isOutletBlocked(ServerLevel level, BlockPos outletAirPos, BlockState outletAirState,
                Direction fromDir, Direction outletFace) {
            return !outletAirState.getCollisionShape(level, outletAirPos).isEmpty();
        }

        @Override
        public void publishLevelSnapshot(ServerLevel level, List<TrainTubeActiveVent> activeVents,
                Map<BlockPos, Integer> machineServedVents) {
        }

        @Override
        public void clearLevel(@Nullable ServerLevel level) {
        }
    };

    private static volatile Provider provider = NOOP_PROVIDER;
    private static volatile BiConsumer<ResourceKey<Level>, List<TrainTubeActiveVent>> clientVentListener =
            (dimension, vents) -> {};

    private TrainTubeClimateBridge() {
    }

    public static void installProvider(Provider impl) {
        provider = impl == null ? NOOP_PROVIDER : impl;
    }

    public static Provider provider() {
        return provider;
    }

    public static boolean hasProvider() {
        return provider != NOOP_PROVIDER;
    }

    public static void installClientVentListener(BiConsumer<ResourceKey<Level>, List<TrainTubeActiveVent>> listener) {
        clientVentListener = listener == null ? (dimension, vents) -> {} : listener;
    }

    public static void dispatchClientVents(ResourceKey<Level> dimension, List<TrainTubeActiveVent> vents) {
        clientVentListener.accept(dimension, vents);
    }
}
