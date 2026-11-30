package dimblend.band;

import dimblend.network.CoreClientReceivers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 服务端 → 客户端：区域进度条上列车标记的两端世界 X（车头 / 车尾），以及是否画成警戒红。
 *
 * <p>参照位置必须在服务端算：force-load 票据只在 {@code ServerSubLevelContainer} 里，
 * 客户端接口（{@code SubLevelAccess}）没有任何票据信息；而且 sable 网络跟踪超过 320 格就把
 * 整个 sublevel 从客户端删掉。服务端只在“本维度存在有票据且 |z| ≤ 7 的 sable”且位置变化时
 * 下发，客户端缓存最近一次值，因此玩家跑远后标记停在最后位置，
 * 不再整条消失（需求 #6）。</p>
 *
 * <p>{@code headX}/{@code tailX} 是整列挂接链的世界包围盒两端（见 {@link BandTrainMath#Candidate}），
 * 这样 HUD 能同时画出“车头 &gt;”和“车尾 [”，而不是把整列车的标记挤在一节车的中心。</p>
 *
 * <p>{@code alert} 只有 {@link dimblend.api.BandTrainMarker#override()} 生效时才为 true：那时
 * 目标由模组指定（龙巢），不受 320 格候选窗口限制，白线按需求 §3.3 画成红色。警戒只有一个点，
 * 因此两端相等。旧版只有一个 double，客户端与旧服务端不兼容，但这条通道随本模组一起发版，
 * 不存在跨版本混用。</p>
 */
public record BandTrainPayload(double headX, double tailX, boolean alert) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<BandTrainPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("dimblend", "band_train"));

    public static final StreamCodec<FriendlyByteBuf, BandTrainPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, BandTrainPayload::headX,
            ByteBufCodecs.DOUBLE, BandTrainPayload::tailX,
            ByteBufCodecs.BOOL, BandTrainPayload::alert,
            BandTrainPayload::new);

    /** No marker in a fresh player or dimension snapshot. Uses the existing double fields. */
    public static final BandTrainPayload EMPTY = at(Double.NaN, false);

    /** 只有一个点要标（警戒目标 / 清警戒时沿用的旧位置）。 */
    public static BandTrainPayload at(double x, boolean alert) {
        return new BandTrainPayload(x, x, alert);
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, BandTrainPayload::handle);
    }

    @Override
    public CustomPacketPayload.Type<BandTrainPayload> type() {
        return TYPE;
    }

    private static void handle(BandTrainPayload payload, IPayloadContext context) {
        // PayloadRegistrar already wraps handlers onto the main thread.
        CoreClientReceivers.BAND_TRAIN.accept(payload, context);
    }
}
