package dimblend.radio.client;

import dimblend.radio.DimBlendRadio;
import dimblend.radio.net.ClientRadioState;
import dimblend.radio.net.RadioClientHandlers;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class RadioClientSetup {
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        RadioClientHandlers.install(ClientRadioState::apply, RadioTuneClient::receive);
    }

    private RadioClientSetup() {
    }
}
