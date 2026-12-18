package dimblend.experience.compat.tacz.killfeed;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 击杀信息全局广播的 S2C 包注册（批次 1219）。
 *
 * <p>与 {@code AmmoModNetwork} 各自独立一版协议（{@link #PROTOCOL_VERSION} = {@code "1"}），
 * 包体只有原版类型，故<b>无条件注册</b>：即使某一端没装 TaCZ / {@code tacz_kill_feed}，
 * 通道两侧都认识这个 payload id，不会因为未注册 payload 掉线；客户端接收端
 * （{@code TaczKillFeedClient}）在缺 {@code tacz_kill_feed} 时静默丢弃。</p>
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class KillFeedNetwork {

    private static final String PROTOCOL_VERSION = "1";

    /** Client sink installed by {@code DimBlendClient}; silent no-op when absent (dedicated server side). */
    public static final ClientPayloadReceiver<KillFeedBroadcastPayload> BROADCAST_RECEIVER =
            new ClientPayloadReceiver<>();

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(KillFeedBroadcastPayload.TYPE, KillFeedBroadcastPayload.STREAM_CODEC,
                BROADCAST_RECEIVER::handle);
    }

    private KillFeedNetwork() {
    }
}