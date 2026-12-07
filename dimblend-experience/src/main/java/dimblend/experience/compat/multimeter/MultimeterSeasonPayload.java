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
 * 万用表日历读数（S2C）。只携带「哪一维度的哪个图族/帧号」，不携带任何
 * Serene Seasons 类型——服务端读季节、客户端按帧号贴图，两端解耦。
 *
 * <p>协议 v2：比 v1 多一个 {@code tropical}。温带帧 0..11 对应
 * {@code calendar_00..11.png}；热带帧 0..5 对应 {@code tropical_calendar_00..05.png}，
 * 两套编号口径见 {@link MultimeterCalendarRules}。{@link #NO_FRAME}（-1）是双端
 * 「清空日历」哨兵：卸下万用表、季节读不到、维度不匹配都走它。</p>
 *
 * <p>构造器（也就是解码路径）把任何越界/非法帧降到 {@link #NO_FRAME}，坏包只会让日历
 * 消失，不会把客户端贴图索引打穿。</p>
 */
public record MultimeterSeasonPayload(ResourceKey<Level> dimension, boolean tropical, int frame)
        implements CustomPacketPayload {

    /** 双端清空哨兵：两族都不合法的帧号。 */
    public static final int NO_FRAME = MultimeterCalendarRules.NO_FRAME;

    public static final CustomPacketPayload.Type<MultimeterSeasonPayload> TYPE = new CustomPacketPayload.Type<>(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "multimeter_season"));

    public static final StreamCodec<ByteBuf, MultimeterSeasonPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ResourceKey.streamCodec(Registries.DIMENSION), MultimeterSeasonPayload::dimension,
                    ByteBufCodecs.BOOL, MultimeterSeasonPayload::tropical,
                    ByteBufCodecs.VAR_INT, MultimeterSeasonPayload::frame,
                    MultimeterSeasonPayload::new);

    public MultimeterSeasonPayload {
        frame = MultimeterCalendarRules.sanitizeFrame(tropical, frame);
    }

    /** 是否真的带了一个可画的帧（{@link #NO_FRAME} 为假）。 */
    public boolean hasFrame() {
        return frame != NO_FRAME;
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
