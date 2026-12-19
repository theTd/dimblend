package dimblend.spyglass.client;

import dimblend.spyglass.DimBlendSpyglass;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Client input for the three-step spyglass scroll zoom.
 *
 * <p>While the player is scoping (see {@link SpyglassScopeGate#isScoping}):
 * <ul>
 *   <li><b>Mouse wheel</b> ({@code InputEvent.MouseScrollingEvent}): scrolling forward zooms in one
 *       level, backward zooms out one level. The event is <b>always</b> cancelled while scoping so
 *       scrolling past either end never reaches vanilla's hotbar {@code swapPaint} (which would
 *       switch items and lower the spyglass).</li>
 *   <li><b>Mouse turn sensitivity</b> ({@code CalculatePlayerTurnEvent}): vanilla's scoping branch
 *       turns 1/8 as fast as normal. Below {@link SpyglassZoomState#MAX_LEVEL} the raw sensitivity
 *       is replaced by {@link SpyglassZoomState#compensatedMouseSensitivity} so L0 turns at half
 *       speed, L1 at quarter speed and L2 at vanilla's 1/8 speed. The cinematic camera branch
 *       already uses the normal speed and is left alone.</li>
 * </ul>
 *
 * <p>The zoom level is reset to 0 on every client tick that is not spent scoping (so each raise of
 * the spyglass starts at the default 50% zoom) and on logout.
 *
 * <p>Scoping here is checked without {@code options.hideGui}: vanilla's scoped FOV
 * ({@code AbstractClientPlayer#getFieldOfViewModifier}, first person + {@code isScoping()}) and
 * scoped mouse turn ({@code MouseHandler}, first person + {@code isScoping()}) keep applying while
 * F1 hides the HUD for a clean screenshot, so zoom input must not reset or hand the wheel back to
 * the hotbar in that state. (Render overlays still use {@link SpyglassScopeGate} with the HUD gate.)
 *
 * <p>Client main thread only (all four events fire on the client game bus).
 */
@EventBusSubscriber(modid = DimBlendSpyglass.MODID, value = Dist.CLIENT)
public final class SpyglassZoomInput {

    /** Same predicate as vanilla's scoped FOV / mouse-turn branches, minus the HUD visibility check. */
    private static boolean isScoping(Minecraft minecraft) {
        return minecraft.level != null
                && minecraft.player != null
                && minecraft.screen == null
                && minecraft.options.getCameraType().isFirstPerson()
                && minecraft.player.isScoping();
    }

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!isScoping(minecraft)) {
            return;
        }
        double scrollDeltaY = event.getScrollDeltaY();
        if (scrollDeltaY != 0.0) {
            SpyglassZoomState.setLevel(
                    SpyglassZoomState.stepped(SpyglassZoomState.level(), scrollDeltaY));
        }
        // The wheel belongs to the zoom while the spyglass is raised: consuming it here stops
        // MouseHandler.onScroll before the hotbar swapPaint, so scrolling can never drop the spyglass.
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPlayerTurn(CalculatePlayerTurnEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!isScoping(minecraft) || event.getCinematicCameraEnabled()) {
            return;
        }
        int level = SpyglassZoomState.level();
        if (level >= SpyglassZoomState.MAX_LEVEL) {
            return;
        }
        event.setMouseSensitivity(
                SpyglassZoomState.compensatedMouseSensitivity(event.getMouseSensitivity(), level));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!isScoping(minecraft)) {
            SpyglassZoomState.reset();
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SpyglassZoomState.reset();
    }

    private SpyglassZoomInput() {
    }
}