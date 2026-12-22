package dimblend.experience.advancement.guide;

import dimblend.experience.advancement.GuideAdvancements;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Server-side unread tracking for the 164 page-1 guide advancement cards.
 *
 * <p>Unread cards are stored on the player attachment and survive logout, world re-entry and
 * death ({@code copyOnDeath}). They are removed one card at a time when the client reports
 * that the player actually hover-confirmed that card ({@code AcknowledgeGuideUnreadPayload});
 * merely opening the advancements screen no longer clears them, so cards left unconfirmed
 * survive a relog and are re-synced on login.</p>
 */
public final class GuideUnreadEvents {
    private GuideUnreadEvents() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(GuideUnreadEvents::onAdvancementEarn);
        NeoForge.EVENT_BUS.addListener(GuideUnreadEvents::onAdvancementProgress);
        NeoForge.EVENT_BUS.addListener(GuideUnreadEvents::onLoggedIn);
        NeoForge.EVENT_BUS.addListener(GuideUnreadEvents::onRespawn);
        NeoForge.EVENT_BUS.addListener(GuideUnreadEvents::onChangedDimension);
    }

    private static void onAdvancementEarn(AdvancementEvent.AdvancementEarnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        AdvancementHolder holder = event.getAdvancement();
        if (!GuideAdvancements.isGuideCard(holder)) {
            return;
        }
        GuideUnreadData current = player.getData(GuideUnreadAttachments.UNREAD.get());
        GuideUnreadData next = current.plus(holder.id());
        if (!next.equals(current)) {
            player.setData(GuideUnreadAttachments.UNREAD.get(), next);
        }
        GuideUnreadNetwork.send(player, next.unread(), true);
    }

    private static void onAdvancementProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || event.getProgressType() != AdvancementEvent.AdvancementProgressEvent.ProgressType.REVOKE
                || event.getAdvancementProgress().isDone()) {
            return;
        }
        AdvancementHolder holder = event.getAdvancement();
        if (!GuideAdvancements.isGuideCard(holder)) {
            return;
        }
        GuideUnreadData current = player.getData(GuideUnreadAttachments.UNREAD.get());
        GuideUnreadData next = current.without(holder.id());
        if (next.equals(current)) {
            return;
        }
        player.setData(GuideUnreadAttachments.UNREAD.get(), next);
        GuideUnreadNetwork.send(player, next.unread(), false);
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        sync(event.getEntity());
    }

    private static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        sync(event.getEntity());
    }

    private static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        sync(event.getEntity());
    }

    private static void sync(net.minecraft.world.entity.player.Player entity) {
        if (entity instanceof ServerPlayer player) {
            GuideUnreadData data = player.getData(GuideUnreadAttachments.UNREAD.get());
            GuideUnreadNetwork.send(player, data.unread(), false);
        }
    }
}
