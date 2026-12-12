package dimblend.experience.compat.sable;

import dimblend.experience.DimBlend;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * S2C：某台 Sable 载具当前「正在被岩浆浇淋、进度 &gt; 0 但尚未熔毁」的 plot 方块集合。
 *
 * <p>为什么只发 plot 坐标：{@code VoidFitVoxelizer#forEachProjectedBlock} 产出的 plot 格就是
 * 同一 {@link net.minecraft.server.level.ServerLevel} 里的真实存储格（全局坐标），客户端可用
 * {@link dev.ryanhcode.sable.api.sublevel.SubLevelContainer#getSubLevel(UUID)} 拿到
 * {@code ClientSubLevel}，再用该帧的 {@code renderPose(partialTick)} 把格盒的 8 个角投影到
 * 世界空间——服务端那套 {@code Contact} 世界坐标是每 5 tick 的采样，列车 20 m/s 时会有
 * 一格跳变，不能当渲染锚点。</p>
 *
 * <p>空数组 = 该载具不再有熔毁中方块（熔完、接触中断或特性关闭），客户端据此删除条目。
 * 数组在构造时按 {@code MAX_POSITIONS} 截断；服务端每次下发前自己先排序，客户端只读。</p>
 */
public record SableLavaMeltPayload(UUID subLevelId, long[] plotBlockPositions)
        implements CustomPacketPayload {

    /** 单包坐标上限：客户端线框另有 1024 盒上限，这里只防病态载具撑爆包。 */
    public static final int MAX_POSITIONS = 4096;

    public static final Type<SableLavaMeltPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "sable_lava_melt"));

    public static final StreamCodec<FriendlyByteBuf, SableLavaMeltPayload> STREAM_CODEC =
            StreamCodec.of(SableLavaMeltPayload::write, SableLavaMeltPayload::read);

    public SableLavaMeltPayload {
        if (plotBlockPositions == null) {
            plotBlockPositions = new long[0];
        } else if (plotBlockPositions.length > MAX_POSITIONS) {
            plotBlockPositions = Arrays.copyOf(plotBlockPositions, MAX_POSITIONS);
        }
    }

    /** 该载具是否已没有熔毁中方块。 */
    public boolean isEmpty() {
        return plotBlockPositions.length == 0;
    }

    private static void write(FriendlyByteBuf buffer, SableLavaMeltPayload payload) {
        buffer.writeUUID(payload.subLevelId());
        long[] positions = payload.plotBlockPositions();
        buffer.writeVarInt(positions.length);
        for (long position : positions) {
            buffer.writeLong(position);
        }
    }

    private static SableLavaMeltPayload read(FriendlyByteBuf buffer) {
        UUID subLevelId = buffer.readUUID();
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_POSITIONS) {
            throw new DecoderException("SableLavaMeltPayload position count out of range: " + count);
        }
        long[] positions = new long[count];
        for (int index = 0; index < count; index++) {
            positions[index] = buffer.readLong();
        }
        return new SableLavaMeltPayload(subLevelId, positions);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
