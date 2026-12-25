package dimblend.experience.jump;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * C2S：客户端已经权威地做完了二段跳位移，这个包让服务端做三件事——
 * 重置该玩家的下落高度（覆盖「被天花板完全挡住、没有向上位移包」的角落）、向
 * 其他玩家广播 cloud 粒子，并携带客户端 {@code resetFallDistance()} <b>之前</b>
 * 的 {@code fallDistance}，供服务端判定「落地喷射」（下落超过 16 格时触发二段跳）。
 * 服务端自己读 {@code player.fallDistance} 不可靠：同 tick 的向上移动包会把它清零。
 *
 * <p>服务端**不得**改 {@code deltaMovement} 或置 {@code hurtMarked}：那会让
 * {@code ClientboundSetEntityMotionPacket} 覆写客户端预测，复现旧第三方二段跳
 * 兼容的跳跃抖动/回弹。</p>
 */
public record MidAirJumpPayload(float fallDistance) implements CustomPacketPayload {

    public static final Type<MidAirJumpPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "mid_air_jump"));

    public static final StreamCodec<ByteBuf, MidAirJumpPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.FLOAT, MidAirJumpPayload::fallDistance, MidAirJumpPayload::new);

    /** 负值 / NaN / 无穷一律按 0 处理：客户端只应上报非负的累计下落高度。 */
    public MidAirJumpPayload {
        fallDistance = MidAirJumpRules.sanitizeFallDistance(fallDistance);
    }

    /** 兼容旧的空包体调用点（等价于上报 0 格下落）。 */
    public MidAirJumpPayload() {
        this(0.0F);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}