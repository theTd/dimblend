package dimblend.experience.compat.create;

import dimblend.experience.DimBlend;
import dimblend.experience.network.ClientPayloadReceiver;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 列车汽笛 payload 注册（MOD 总线）。 */
@EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class TrainHornNetwork {

    public static final ClientPayloadReceiver<TrainHornPayload> HORN_RECEIVER = new ClientPayloadReceiver<>();

    private TrainHornNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playToClient(TrainHornPayload.TYPE, TrainHornPayload.STREAM_CODEC,
                HORN_RECEIVER::handle);
    }

    @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.GAME)
    public static final class SignalCleanup {
        @SubscribeEvent
        public static void onLevelUnload(LevelEvent.Unload event) {
            if (event.getLevel() instanceof ServerLevel level && ModList.get().isLoaded("create")) {
                TrainHorn.clearSignals(level.dimension());
            }
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            if (ModList.get().isLoaded("create")) {
                TrainHorn.clearSignals();
            }
        }
    }
}
