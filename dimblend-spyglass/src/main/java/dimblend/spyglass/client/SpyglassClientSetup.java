package dimblend.spyglass.client;

import dimblend.spyglass.DimBlendSpyglass;
import dimblend.spyglass.net.SpyglassOtherMarksHandlers;
import dimblend.spyglass.net.SpyglassSnapshotHandlers;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Client-only wiring for payload handlers. The common network registration uses neutral delegates.
 */
@EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class SpyglassClientSetup {
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        SpyglassSnapshotHandlers.install(SpyglassClientState::apply);
        SpyglassOtherMarksHandlers.install(SpyglassClientState::applyOtherMarks);
    }

    private SpyglassClientSetup() {
    }
}
