package dimblend.experience.tuning;

import dimblend.experience.DimBlend;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@EventBusSubscriber(modid = DimBlend.MODID)
public final class TuningEvents {
    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        // Any player may open the tuning panel: it edits shared server settings, not operator tools.
        // The player context is still required; a console sender has no panel to open.
        event.getDispatcher().register(Commands.literal("dbx")
                .then(Commands.literal("tune")
                        .executes(context -> {
                            TuningNetwork.open(context.getSource().getPlayerOrException());
                            return 1;
                        })));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            TuningNetwork.send(player, false, "", "");
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            TuningBatchHandler.forget(player);
        }
    }

    @SubscribeEvent
    public static void serverStarted(ServerStartedEvent event) {
        KeepInventoryConfigSync.push(event.getServer());
    }

    @SubscribeEvent
    public static void serverStopping(ServerStoppingEvent event) {
        TuningBatchHandler.reset();
    }

    private TuningEvents() {
    }
}
