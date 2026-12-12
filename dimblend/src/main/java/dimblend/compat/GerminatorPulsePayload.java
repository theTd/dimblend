package dimblend.compat;

import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * S2C pulse: Voidscape 催熟机刚消耗 10 mB 虚空晶液完成一次「施加」。
 *
 * <p>只带方块坐标，不带范围/时长：9x9x9 与 1 s 是双方共享的常量
 * （{@link VoidscapeGerminator#RADIUS} 与客户端 {@code GerminatorOutlineRenderer}），
 * 每次施加重发同一个坐标即可，客户端按到达时刻重置计时。</p>
 *
 * <p>接收端由客户端 setup 通过 {@link #setSink} 安装；专用服务器上 sink 永远为空，
 * 所以本类不引用任何客户端类型（AGENTS.md：common 类零客户端类）。</p>
 */
public record GerminatorPulsePayload(BlockPos pos) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<GerminatorPulsePayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("dimblend", "germinator_pulse"));

    public static final StreamCodec<FriendlyByteBuf, GerminatorPulsePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, GerminatorPulsePayload::pos,
            GerminatorPulsePayload::new);

    /** 客户端渲染器的唯一入口；只有 {@code DimBlendClient} 会写，别处只读。 */
    private static volatile Consumer<BlockPos> sink;

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, GerminatorPulsePayload::handle);
    }

    /** 客户端 setup 时装接收器；服务端不调用，sink 保持 null，包被静默丢弃。 */
    public static void setSink(@Nullable Consumer<BlockPos> receiver) {
        sink = receiver;
    }

    @Override
    public CustomPacketPayload.Type<GerminatorPulsePayload> type() {
        return TYPE;
    }

    private static void handle(GerminatorPulsePayload payload, IPayloadContext context) {
        // PayloadRegistrar already wraps handlers onto the main thread.
        Consumer<BlockPos> receiver = sink;
        if (receiver != null) {
            receiver.accept(payload.pos());
        }
    }
}
