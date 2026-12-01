package dimblend.experience.compat.create;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 列车汽笛 S2C 动作包：服务端在特殊模式红石上升沿广播开始，在红石下降沿广播停止，
 * 旋转维度全维度发送，其他维度向投影后世界坐标 528 格内玩家发送。客户端据此起播 {@code TrainHornSoundInstance}
 * 并登记「张嘴 + 音符粒子」窗口，或立即收尾。
 *
 * <p><b>2026-10-31「沿开始、电平结束」后，下降沿重新成为停止包的生产方</b>（取代
 * 2026-10-26 规则 B 的「断电不下发停止包」）：信号中断即广播 {@code start=false}，
 * 客户端淡出并当场清窗口。</p>
 *
 * @param pos 汽笛所在方块位置（plot 坐标——Sable 结构上为子层级坐标，客户端每 tick
 *            投影到结构当前世界位置，声源随结构移动）
 * @param hornKind {@link TrainHorn.HornKind} 序号（停止包忽略）
 * @param pitch 触发时刻按汽笛自身音高值 v 算出的 2^(v−1)（服务端权威，停止包忽略）
 * @param start true = 起播，false = 立即停止（淡出）
 * @param dimensionWide 全维度广播，客户端跳过距离衰减
 * @param fadeInTicks 淡入时长（tick），0 表示立即达到目标音量
 */
public record TrainHornPayload(BlockPos pos, byte hornKind, float pitch, boolean start,
        boolean dimensionWide, int fadeInTicks)
        implements CustomPacketPayload {

    public static final Type<TrainHornPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "train_horn"));

    public static final StreamCodec<ByteBuf, TrainHornPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            TrainHornPayload::pos,
            ByteBufCodecs.BYTE,
            TrainHornPayload::hornKind,
            ByteBufCodecs.FLOAT,
            TrainHornPayload::pitch,
            ByteBufCodecs.BOOL,
            TrainHornPayload::start,
            ByteBufCodecs.BOOL,
            TrainHornPayload::dimensionWide,
            ByteBufCodecs.VAR_INT,
            TrainHornPayload::fadeInTicks,
            TrainHornPayload::new);

    public TrainHornPayload {
        fadeInTicks = Math.max(0, fadeInTicks);
    }

    public TrainHornPayload(BlockPos pos, byte hornKind, float pitch, boolean start) {
        this(pos, hornKind, pitch, start, false, 0);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
