package dimblend.experience.compat.deeperdarker;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 幽匿传讯器绑定方块外框同步通道（MOD 总线，不含任何客户端类引用）。
 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class SculkTransmitterBoundNetwork {

    public static final ClientPayloadReceiver<SculkTransmitterBoundPayload> RECEIVER = new ClientPayloadReceiver<>();

    private SculkTransmitterBoundNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(
                SculkTransmitterBoundPayload.TYPE,
                SculkTransmitterBoundPayload.STREAM_CODEC,
                RECEIVER::handle);
    }
}
