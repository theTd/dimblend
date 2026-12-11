package dimblend.experience.advancement;

import dimblend.carwash.api.CarwashCleanedEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class DblCarwashEventListeners {
    private DblCarwashEventListeners() {
    }

    public static void register() {
        Listeners.register();
    }

    private static final class Listeners {
        private static void register() {
            NeoForge.EVENT_BUS.addListener(Listeners::onCarwashCleaned);
        }

        private static void onCarwashCleaned(CarwashCleanedEvent event) {
            if (event.isCreativeSlab()) {
                DblNearbyPlayers.forEachCleaningNearestSubLevel(
                        event.getLevel(), event.getPos(), event.getBlockEntity(), DblCarwashCriteria::isHoldingWashTool,
                        player -> DblAdvancements.award(player, DblAdvancements.SHES_GORGEOUS,
                                DblAdvancements.CRITERION_CLEANED_CREATIVE_SLAB));
            }
        }
    }
}
