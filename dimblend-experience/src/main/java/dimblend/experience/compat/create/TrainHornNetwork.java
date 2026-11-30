package dimblend.experience.compat.create;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 列车汽笛 payload 注册（MOD 总线）。 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class TrainHornNetwork {

    public static final ClientPayloadReceiver<TrainHornPayload> HORN_RECEIVER = new ClientPayloadReceiver<>();

    private TrainHornNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(TrainHornPayload.TYPE, TrainHornPayload.STREAM_CODEC,
                HORN_RECEIVER::handle);
    }
}
