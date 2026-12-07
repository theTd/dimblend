package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import java.util.concurrent.atomic.AtomicInteger;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class TuningConfigEvents {
    /**
     * One note per <b>experience</b> config save made by {@link TuningBatchHandler}. The batch
     * publishes one authoritative snapshot of its own, so the Reloading echo must not broadcast a
     * second one. Other owners' configs fire on their own mod bus and never reach this listener,
     * which is why only the EXPERIENCE persist is counted.
     */
    private static final AtomicInteger selfSaves = new AtomicInteger();

    static void noteSelfSave() {
        selfSaves.incrementAndGet();
    }

    /** Drops tokens left by a save whose echo never arrived, so they cannot swallow a later reload. */
    static void resetSelfSaveTokens() {
        selfSaves.set(0);
    }

    @SubscribeEvent
    public static void reload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getType() != ModConfig.Type.SERVER) {
            return;
        }
        if (selfSaves.getAndUpdate(value -> value > 0 ? value - 1 : 0) > 0) {
            // Echo of our own save: the transaction already publishes one authoritative snapshot.
            return;
        }
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            // The keepInventory projection is idempotent and must follow any experience config edit,
            // including a hand-edited file. Config.SPEC is package-private, so identify our file by
            // mod id instead.
            if (DimBlend.MODID.equals(event.getConfig().getModId())) {
                KeepInventoryConfigSync.push(server);
            }
            server.execute(() -> TuningNetwork.broadcast(server));
        }
    }

    private TuningConfigEvents() {
    }
}
