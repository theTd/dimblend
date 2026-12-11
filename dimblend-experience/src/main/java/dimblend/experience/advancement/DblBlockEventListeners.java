package dimblend.experience.advancement;

import dimblend.blocks.api.FragileStoneFormedEvent;
import dimblend.blocks.api.PullRingPulledEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class DblBlockEventListeners {
    private DblBlockEventListeners() {
    }

    public static void register() {
        Listeners.register();
    }

    private static final class Listeners {
        private static void register() {
            NeoForge.EVENT_BUS.addListener(Listeners::onFragileStoneFormed);
            NeoForge.EVENT_BUS.addListener(Listeners::onPullRingPulled);
        }

        private static void onFragileStoneFormed(FragileStoneFormedEvent event) {
            DblNearbyPlayers.forEachWithin(event.getLevel(), event.getPos(), 4.0,
                    player -> DblAdvancements.award(player, DblAdvancements.NOPE_COBBLE,
                            DblAdvancements.CRITERION_FRAGILE_STONE_FORMED));
        }

        private static void onPullRingPulled(PullRingPulledEvent event) {
            var player = event.getPlayer();
            PullRingHornTracker.forServer(event.getLevel().getServer()).recordPull(
                    player.getUUID(), event.getLevel().getServer().getTickCount());
        }
    }
}
