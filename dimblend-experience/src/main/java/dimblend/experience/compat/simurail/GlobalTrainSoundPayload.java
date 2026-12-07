package dimblend.experience.compat.simurail;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import java.util.Objects;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * PLAY S2C：一条「全服、无衰减、跟随听者」的一次性播报（批次 1207 · 条目 16）。
 *
 * <p>批次 1205 的末影刹车走的是 vanilla {@link net.minecraft.network.protocol.game.ClientboundSoundPacket}：
 * 每个收件玩家用自己的世界坐标当声源，客户端生成 {@code Attenuation.LINEAR} 的
 * {@code SimpleSoundInstance}，可闻半径 = {@code max(volume,1) × 16 = 41.6} 格。列车一动
 * （20 m/s 约 2.1 s、40 m/s 约 1.0 s）声源就被落在后面，5.011 s 的素材只剩开头一声——这正是
 * 用户报的「只有一声」。本包不带世界坐标：客户端固定建
 * {@code Attenuation.NONE + relative=true + (0,0,0)} 的实例，声源永远贴在听者耳朵上，
 * 距离/方位/维度都不再影响它。</p>
 *
 * <p>字段只有 {@code soundId / volume / pitch}：服务端不解析声音内容，客户端按登记 id
 * 查 {@code BuiltInRegistries.SOUND_EVENT}。构造与解码都做规范化校验，畸形包在边界即拒：
 * volume ∈ (0, {@link #MAX_VOLUME}]（2.60 的末影刹车在范围内，且给未来调参留头寸）、
 * pitch ∈ [{@link #MIN_PITCH}, {@link #MAX_PITCH}]、都必须有限。上限不是凭空来的：
 * vanilla {@code SoundEngine} 会把音量 clamp 到 1.0，唯一放行路径是
 * {@code TrainBrakeSoundEngineVolumeMixin}（按 {@code ender_brake} 的登记 id 识别、
 * 封顶 {@code TrainBrakeServiceImpl.ENDER_VOLUME}），所以这里放宽到 4.0 也不会失控。</p>
 *
 * <p>协议版本由 {@link TrainDeadmanNetwork} 统一持有（{@code "3"} → {@code "4"}）。</p>
 */
public record GlobalTrainSoundPayload(ResourceLocation soundId, float volume, float pitch)
        implements CustomPacketPayload {

    /**
     * 允许的最大线性音量。2.60（末影刹车）在其中；再高也会被客户端音量 mixin 封顶，
     * 这里只是别让畸形包把 {@code AL_GAIN} 顶到离谱值。
     */
    public static final float MAX_VOLUME = 4.0F;
    /** 允许的最小音调（低于它基本听不出是刹车）。 */
    public static final float MIN_PITCH = 0.1F;
    /** 允许的最大音调。 */
    public static final float MAX_PITCH = 4.0F;

    public GlobalTrainSoundPayload {
        Objects.requireNonNull(soundId, "soundId");
        if (!Float.isFinite(volume) || volume <= 0.0F || volume > MAX_VOLUME) {
            throw new IllegalArgumentException(
                    "global train sound volume must be finite and within (0, " + MAX_VOLUME + "]: " + volume);
        }
        if (!Float.isFinite(pitch) || pitch < MIN_PITCH || pitch > MAX_PITCH) {
            throw new IllegalArgumentException(
                    "global train sound pitch must be finite and within [" + MIN_PITCH + ", " + MAX_PITCH
                            + "]: " + pitch);
        }
    }

    public static final Type<GlobalTrainSoundPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "global_train_sound"));

    public static final StreamCodec<ByteBuf, GlobalTrainSoundPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, GlobalTrainSoundPayload::soundId,
            ByteBufCodecs.FLOAT, GlobalTrainSoundPayload::volume,
            ByteBufCodecs.FLOAT, GlobalTrainSoundPayload::pitch,
            GlobalTrainSoundPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
