package dimblend.experience.compat.deeperdarker;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 批次 1229 N10（玩家决策页追加）：服务端 → 客户端同步当前维度所有已被幽匿传讯器绑定的方块坐标，
 * 供客户端在玩家走近时绘制深蓝绿色（幽匿色）高亮边框。
 */
public record SculkTransmitterBoundPayload(ResourceLocation dimension, long[] packedPositions)
        implements CustomPacketPayload {

    public static final Type<SculkTransmitterBoundPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "sculk_transmitter_bounds"));

    private static final StreamCodec<ByteBuf, long[]> LONG_ARRAY_CODEC =
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()).map(
                    list -> {
                        long[] arr = new long[list.size()];
                        for (int i = 0; i < list.size(); i++) {
                            arr[i] = list.get(i);
                        }
                        return arr;
                    },
                    arr -> {
                        List<Long> list = new ArrayList<>(arr.length);
                        for (long v : arr) {
                            list.add(v);
                        }
                        return list;
                    });

    public static final StreamCodec<ByteBuf, SculkTransmitterBoundPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ResourceLocation.STREAM_CODEC, SculkTransmitterBoundPayload::dimension,
                    LONG_ARRAY_CODEC, SculkTransmitterBoundPayload::packedPositions,
                    SculkTransmitterBoundPayload::new);

    @Override
    public Type<SculkTransmitterBoundPayload> type() {
        return TYPE;
    }
}
