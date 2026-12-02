package dimblend.experience.compat.tacz.ammomod;

import dimblend.experience.DimBlend;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 弹种槽的两个 C2S 包注册（协议版本与 TaCZ 无关，单独一版）。 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class AmmoModNetwork {

    private static final String PROTOCOL_VERSION = "1";

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL_VERSION)
                .playToServer(AmmoModRefitPayload.TYPE, AmmoModRefitPayload.STREAM_CODEC, AmmoModRefitPayload::handle)
                .playToServer(AmmoModUnloadPayload.TYPE, AmmoModUnloadPayload.STREAM_CODEC, AmmoModUnloadPayload::handle);
    }

    private AmmoModNetwork() {
    }
}
