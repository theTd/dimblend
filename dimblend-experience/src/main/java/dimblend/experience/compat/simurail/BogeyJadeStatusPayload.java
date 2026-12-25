package dimblend.experience.compat.simurail;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * S2C：一个维度内全部物理转向架的 Jade 状态快照（服务端权威）。
 *
 * <p>为什么不用 Jade 的 {@code IServerDataProvider}：Jade 15.10.5 的
 * {@code BlockAccessorImpl#handleRequest} 按 {@code pos.distSqr(player.blockPosition())}
 * 截断服务端数据请求，而 Sable 子层级方块的 plot 坐标离玩家数百万格，请求必被丢弃；
 * 而且客户端 plot 侧的红石信号传播、联挂编组被动刹车、Create 选项/转速同步都不保证与
 * 服务端一致。所以状态由 {@link BogeyJadeStatusSync} 在服务端算好、只在变化时按维度广播，
 * 客户端 {@link ClientBogeyJadeStatus} 只是纯查表。</p>
 *
 * <p>键是 plot 坐标下的 {@link BlockPos}（Sable 的每个子层级 plot 占用互不重叠的区块区间，
 * 同一维度内不同子层级不会撞坐标）。条目上限 {@link #MAX_ENTRIES}，极端超限时只保留
 * 先到的条目（读侧仍消费完整流，不会失步）；未命中快照的坐标由调用方回落本地计算。</p>
 */
public record BogeyJadeStatusPayload(ResourceKey<Level> dim, Map<BlockPos, BogeyJadeStatus> statuses)
        implements CustomPacketPayload {

    public static final Type<BogeyJadeStatusPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "bogey_jade_status"));

    /** 单个维度快照的条目上限（现实车队的转向架数远小于此值）。 */
    public static final int MAX_ENTRIES = 2048;

    public BogeyJadeStatusPayload {
        dim = java.util.Objects.requireNonNull(dim, "dim");
        statuses = statuses == null || statuses.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(statuses));
    }

    public static final StreamCodec<FriendlyByteBuf, BogeyJadeStatusPayload> STREAM_CODEC =
            StreamCodec.of(
                    (FriendlyByteBuf buf, BogeyJadeStatusPayload payload) -> {
                        buf.writeResourceLocation(payload.dim().location());
                        buf.writeVarInt(payload.statuses().size());
                        for (Map.Entry<BlockPos, BogeyJadeStatus> entry : payload.statuses().entrySet()) {
                            BlockPos pos = entry.getKey();
                            buf.writeInt(pos.getX());
                            buf.writeInt(pos.getY());
                            buf.writeInt(pos.getZ());
                            buf.writeByte(entry.getValue().id());
                        }
                    },
                    (FriendlyByteBuf buf) -> {
                        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
                        int size = buf.readVarInt();
                        int safeSize = Math.min(size, MAX_ENTRIES);
                        Map<BlockPos, BogeyJadeStatus> statuses = new LinkedHashMap<>();
                        for (int i = 0; i < size; i++) {
                            BlockPos pos = new BlockPos(buf.readInt(), buf.readInt(), buf.readInt());
                            BogeyJadeStatus status = BogeyJadeStatus.byId(buf.readByte());
                            if (i < safeSize && status != null) {
                                statuses.put(pos, status);
                            }
                        }
                        return new BogeyJadeStatusPayload(dim, statuses);
                    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}