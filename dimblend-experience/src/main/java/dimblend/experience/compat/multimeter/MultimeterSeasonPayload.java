package dimblend.experience.compat.multimeter;

import dimblend.experience.DimBlend;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * 万用表日历读数（S2C）。只携带「哪一维度的哪个节气」，不携带任何
 * Serene Seasons 类型——服务端读季节、客户端按帧号贴图，两端解耦。
 *
 * <p>{@code subSeasonFrame} 是 Serene Seasons {@code Season.SubSeason} 的
 * ordinal（0 = EARLY_SPRING … 11 = LATE_WINTER，与它的 {@code calendar_00..11}
 * 物品贴图一一对应）；构造器做 0..11 兜底，坏包只退化成某个合法帧，不会让客户端
 * 贴图越界。</p>
 */
public record MultimeterSeasonPayload(ResourceKey<Level> dimension, int subSeasonFrame)
        implements CustomPacketPayload {

    public static final int MIN_FRAME = 0;
    public static final int MAX_FRAME = 11;

    public static final CustomPacketPayload.Type<MultimeterSeasonPayload> TYPE = new CustomPacketPayload.Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "multimeter_season"));

    public static final StreamCodec<ByteBuf, MultimeterSeasonPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ResourceKey.streamCodec(Registries.DIMENSION), MultimeterSeasonPayload::dimension,
                    ByteBufCodecs.VAR_INT, MultimeterSeasonPayload::subSeasonFrame,
                    MultimeterSeasonPayload::new);

    public MultimeterSeasonPayload {
        subSeasonFrame = clampFrame(subSeasonFrame);
    }

    /** 合法帧号夹取（0..11）；HUD 侧同口径复核。 */
    public static int clampFrame(int frame) {
        return Math.max(MIN_FRAME, Math.min(MAX_FRAME, frame));
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
