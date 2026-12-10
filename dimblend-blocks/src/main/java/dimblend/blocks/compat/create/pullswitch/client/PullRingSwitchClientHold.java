package dimblend.blocks.compat.create.pullswitch.client;

import dimblend.blocks.compat.create.pullswitch.PullRingSwitchClientBridge;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchReleasePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.ConnectionProtocol;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.lwjgl.glfw.GLFW;

/**
 * Client half of the pull ring switch: remembers that the local player pulled a ring, and tells the server once when
 * the use key comes back up.
 *
 * <p>The server alone cannot see the release. Vanilla re-sends a right click every 4 ticks while the key is down and
 * then simply stops, so the server only knows a hold ended {@code REPEAT_TAIL_TICKS} after the last repeat. This class
 * closes that gap to the exact {@code RELEASE_TAIL_TICKS} (0.2s) the player asked for.</p>
 *
 * <p><b>Why the raw input events are watched too.</b> {@code options.keyUse.isDown()} is only sampled once per client
 * tick. A tap that goes down and up between two ticks, with the crosshair moved onto another
 * block and the key pressed again before the next sample, reads as "still down" and the old ring would wait out the
 * server's 10-tick fallback. {@link InputEvent.MouseButton.Post} and {@link InputEvent.Key} report every edge, so the
 * release is latched as {@link #releaseObserved} the moment it happens. The packet is normally still sent from
 * {@link ClientTickEvent.Post} and not from the GLFW callback, so the block interaction of the same tick has already
 * been written ahead of it.</p>
 *
 * <p><b>Why a pull may send it instead.</b> {@link PullRingSwitchClientBridge} is notified from the block's
 * {@code pull}, i.e. from inside vanilla's click prediction ({@code MultiPlayerGameMode#startPrediction} calls
 * {@code performUseItemOn} first and writes the {@code ServerboundUseItemOnPacket} only after it returns). A release
 * latched for ring A therefore has to be flushed from {@link #markPulled()} before the hold switches to ring B:
 * letting go of A and pressing B between the same two client ticks means the next tick's {@code handleKeybinds()} pulls
 * B before {@link ClientTickEvent.Post} ever runs. Sending there keeps the stream in the order the player acted —
 * release A (the server ends every hold of this player, A included) and then the click that starts holding B. Left to
 * the tick end it would be inverted: A would linger to the 10-tick fallback, and that late bare release would also
 * cut off the fresh hold of B.</p>
 *
 * <p>The packet is a bare "I let go", not a position, because a single release should end every ring that player holds
 * — including rings inside a Sable moving train, where the client cannot name a world position at all. Whether a
 * particular switch survives the release (a tap keeps its full second) is decided server-side.</p>
 */
public final class PullRingSwitchClientHold {
    private static boolean holding;
    /** Latched by the raw key/mouse release of the use key; cleared by the next pull and when the release is sent. */
    private static boolean releaseObserved;

    private PullRingSwitchClientHold() {
    }

    public static void register() {
        PullRingSwitchClientBridge.install(PullRingSwitchClientHold::markPulled);
        NeoForge.EVENT_BUS.addListener(PullRingSwitchClientHold::onMouseButton);
        NeoForge.EVENT_BUS.addListener(PullRingSwitchClientHold::onKey);
        NeoForge.EVENT_BUS.addListener(PullRingSwitchClientHold::onClientTick);
        NeoForge.EVENT_BUS.addListener(PullRingSwitchClientHold::onLoggingOut);
    }

    /**
     * The local player just pulled a ring (or pressed on a switch again while already holding one).
     *
     * <p>A release latched since the previous pull belongs to the previous hold and is sent right here, before this
     * new hold takes over the state: this method runs ahead of the click's own packet, so the release still lands in
     * front of it. That covers "let go of ring A, aim at ring B, press" inside one tick — A ends at its 0.2s tail
     * instead of the 10-tick fallback, and B's click is not cancelled by a release that arrives after it.</p>
     *
     * <p>A press with nothing latched sends nothing here — that is the fresh pull, and also a second ring grabbed while
     * the first is still held. Its {@code UseItemOn} therefore still goes out ahead of the release that
     * {@link #onClientTick} writes at the end of the tick.</p>
     */
    private static void markPulled() {
        if (holding && releaseObserved) {
            sendRelease(Minecraft.getInstance());
        }
        holding = true;
        // Every pull starts a fresh hold: a release latched before it belongs to the previous one. Re-pulling the same
        // ring after letting go therefore renews smoothly instead of cancelling the new hold one tick later.
        releaseObserved = false;
    }

    private static void onMouseButton(InputEvent.MouseButton.Post event) {
        if (holding && event.getAction() == GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyUse.matchesMouse(event.getButton())) {
            releaseObserved = true;
        }
    }

    private static void onKey(InputEvent.Key event) {
        if (holding && event.getAction() == GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyUse.matches(event.getKey(), event.getScanCode())) {
            releaseObserved = true;
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (!holding) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // A screen opening also counts as letting go: the key map stops reporting the press while a GUI is up, and
        // holding the state across it would leave the switch lit until the player happens to right-click again.
        // A latched release wins over isDown(): by now the key may already be down again for the next click elsewhere,
        // and that next click must not keep this ring alive. A press on a switch never reaches this branch with a
        // latched release anyway: markPulled() already flushed it before the hold moved to that switch.
        if (!releaseObserved && minecraft.player != null && minecraft.level != null && minecraft.screen == null
                && minecraft.options.keyUse.isDown()) {
            return;
        }
        holding = false;
        releaseObserved = false;
        sendRelease(minecraft);
    }

    /**
     * Puts the bare "I let go" on the wire, if this client is in a state where it can. The caller owns
     * {@link #holding} and {@link #releaseObserved}; this method only sends.
     */
    private static void sendRelease(Minecraft minecraft) {
        ClientPacketListener connection = minecraft.getConnection();
        // Disconnecting or sitting on the title screen leaves no one to release for; see MouseClickMixin, which
        // guards the same way so sendToServer never trips over a null player/connection.
        if (minecraft.player == null || connection == null) {
            return;
        }
        // A client with this mod may talk to a server without it: NeoForge would throw on sendToServer, so ask the
        // same check the network layer uses first (see MouseClickMixin in dimblend-experience). The payload is also
        // registered as optional, so a server that never declared it passes the handshake instead of refusing it.
        if (!NetworkRegistry.hasChannel(connection.getConnection(), ConnectionProtocol.PLAY,
                PullRingSwitchReleasePayload.TYPE.id())) {
            return;
        }
        PacketDistributor.sendToServer(PullRingSwitchReleasePayload.INSTANCE);
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        holding = false;
        releaseObserved = false;
    }
}
