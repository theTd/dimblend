package dimblend.experience.compat.simurail;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * PLAY S2C：普通列车刹车持续声的 START/STOP 令牌（批次 1204 · 需求 6）。
 *
 * <p>服务端状态机（{@link TrainBrakeSoundState}）只在真实边沿发一次 START / STOP；
 * 本包把「哪个维度、哪个 epoch、哪些可定位车架声源」带给客户端。STOP 只为同一个
 * epoch 生效——客户端按 epoch 建表，旧 STOP 停不掉新 token，重复投递幂等。</p>
 *
 * <p>声源最多 {@link #MAX_SOURCES} 条，每条 {@code (carriageId, plotPos, worldFallback)}：
 * 客户端优先用 {@code carriageId} 找本地 Sable 子层级逐 tick 跟随位姿；找不到（未跟踪/
 * 已卸载）才退化到发送时的世界坐标 {@code worldFallback}，不再二次投影。坐标必须是
 * 有限值，畸形包在解码/构造期即拒绝。协议 registrar 由 {@code TrainDeadmanNetwork}
 * 统一持有（"2" → "3"）。</p>
 */
public record TrainBrakeSoundPayload(ResourceKey<Level> dim, Action action, long epoch,
                                     List<Source> sources) implements CustomPacketPayload {

    /** 单次 START 的车架声源上限（与既有刹车广播的 48 上限一致）。 */
    public static final int MAX_SOURCES = 48;

    public enum Action {
        START, STOP;

        static Action byIndex(int index) {
            Action[] values = values();
            if (index < 0 || index >= values.length) {
                throw new IllegalArgumentException("unknown brake sound action " + index);
            }
            return values[index];
        }

        int index() {
            return ordinal();
        }
    }

    /** 一条可定位声源；{@code carriageId} 只用于客户端 Sable 跟随，不动服务端拓扑。 */
    public record Source(UUID carriageId, BlockPos plotPos, Vec3 worldFallback) {
        public Source {
            Objects.requireNonNull(carriageId, "carriageId");
            Objects.requireNonNull(plotPos, "plotPos");
            Objects.requireNonNull(worldFallback, "worldFallback");
            requireFinite(worldFallback);
        }
    }

    public TrainBrakeSoundPayload {
        Objects.requireNonNull(dim, "dim");
        Objects.requireNonNull(action, "action");
        if (epoch <= 0L) {
            throw new IllegalArgumentException("epoch must be positive");
        }
        sources = List.copyOf(sources);
        if (sources.size() > MAX_SOURCES) {
            throw new IllegalArgumentException("too many brake sound sources: " + sources.size());
        }
        for (Source source : sources) {
            requireFinite(source.worldFallback());
        }
    }

    public static final Type<TrainBrakeSoundPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "train_brake_sound"));

    /** Bound enum on the wire: only START/STOP decode. */
    public static final StreamCodec<ByteBuf, Action> ACTION_CODEC =
            ByteBufCodecs.VAR_INT.map(Action::byIndex, Action::index);

    /** Three doubles; rejects NaN/infinity on both directions. */
    public static final StreamCodec<ByteBuf, Vec3> VEC3_CODEC = StreamCodec.of(
            (buffer, pos) -> {
                requireFinite(pos);
                buffer.writeDouble(pos.x);
                buffer.writeDouble(pos.y);
                buffer.writeDouble(pos.z);
            },
            buffer -> {
                Vec3 pos = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
                requireFinite(pos);
                return pos;
            });

    public static final StreamCodec<ByteBuf, Source> SOURCE_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Source::carriageId,
            BlockPos.STREAM_CODEC, Source::plotPos,
            VEC3_CODEC, Source::worldFallback,
            Source::new);

    public static final StreamCodec<ByteBuf, List<Source>> SOURCES_CODEC =
            SOURCE_CODEC.apply(ByteBufCodecs.list(MAX_SOURCES));

    public static final StreamCodec<ByteBuf, TrainBrakeSoundPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), TrainBrakeSoundPayload::dim,
            ACTION_CODEC, TrainBrakeSoundPayload::action,
            ByteBufCodecs.VAR_LONG, TrainBrakeSoundPayload::epoch,
            SOURCES_CODEC, TrainBrakeSoundPayload::sources,
            TrainBrakeSoundPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server: START an epoch for one listener with its audible sources. */
    public static void sendStart(ServerLevel level, ServerPlayer player, long epoch, List<Source> sources) {
        PacketDistributor.sendToPlayer(player, new TrainBrakeSoundPayload(level.dimension(), Action.START, epoch, sources));
    }

    /** Server: fade the given epoch out for one original listener. */
    public static void sendStop(ServerLevel level, ServerPlayer player, long epoch) {
        PacketDistributor.sendToPlayer(player, new TrainBrakeSoundPayload(level.dimension(), Action.STOP, epoch, List.of()));
    }

    private static void requireFinite(Vec3 pos) {
        if (!Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
            throw new IllegalArgumentException("brake sound source coordinates must be finite");
        }
    }
}
