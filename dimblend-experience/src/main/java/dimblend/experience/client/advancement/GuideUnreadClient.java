package dimblend.experience.client.advancement;

import dimblend.experience.DimBlend;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.guide.ClearGuideUnreadPayload;
import dimblend.experience.mixin.client.AdvancementToastAccessor;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client glue for the page-1 guide HUD: suppresses the vanilla top-right toast for the 164
 * guide cards, hides the HUD while a screen or F1 is active, clears unread when the player
 * actually opens the advancements screen, and resets on logout.
 */
@EventBusSubscriber(modid = DimBlend.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class GuideUnreadClient {
    private GuideUnreadClient() {
    }

    @SubscribeEvent
    public static void onToastAdd(ToastAddEvent event) {
        if (event.getToast() instanceof AdvancementToast toast) {
            AdvancementHolder holder = ((AdvancementToastAccessor) toast).dimblend$getAdvancement();
            if (GuideAdvancements.isGuideCard(holder)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof AdvancementsScreen) {
            GuideUnreadHud.onAdvancementsOpened();
            if (Minecraft.getInstance().getConnection() != null) {
                PacketDistributor.sendToServer(new ClearGuideUnreadPayload());
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean hidden = minecraft.player == null || minecraft.level == null
                || minecraft.screen != null || minecraft.options.hideGui;
        GuideUnreadHud.setObscured(hidden);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        GuideUnreadHud.reset();
    }
}
