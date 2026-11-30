package dimblend.radio.server;

import dimblend.radio.RadioState;
import dimblend.radio.RadioVolumeRule;
import dimblend.radio.RadioVolumeSettings;
import dimblend.radio.SubLevelProjection;
import dimblend.radio.api.RadioTuning;
import dimblend.radio.net.RadioTunePayloads;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server side of the jukebox tuning screen: opening it, and applying an edit.
 *
 * <p><b>Everything is re-checked here.</b> The screen's own greying-out of controls is a
 * convenience for the player; the server decides. Three things it refuses when opening: a
 * position where no jukebox is, a position that is not a running radio, and a request from a
 * player holding an item (the screen is for an empty-main-hand right-click). A client can send
 * any {@code BlockPos} and any moment it likes, so none of these tests may live only on the client.
 *
 * <p><b>Why the radio must be running to open it.</b> The requirement says "在唱片机进入电台状态后
 * 右键唱片机打开" — the screen belongs to a radio, so a jukebox that is not one has nothing to
 * tune. Refusing also keeps the screen from covering vanilla's own right-click behaviour on a
 * plain jukebox.
 */
public final class RadioTuneService {

    /** The permission level the old {@code dbx tune} panel required, kept unchanged. */
    public static final int REQUIRED_PERMISSION = 2;

    private static final double REACH_SQUARED = 16.0 * 16.0;
    private static final RadioTuneSessions SESSIONS = new RadioTuneSessions();

    public static void open(ServerPlayer player, RadioTunePayloads.Request request) {
        ServerLevel level = player.serverLevel();
        int now = level.getServer().getTickCount();
        if (!SESSIONS.acceptRequest(player.getUUID(), now) || !player.getMainHandItem().isEmpty()) {
            return;
        }
        BlockPos pos = request.pos();
        JukeboxBlockEntity jukebox = reachableJukebox(player, level, pos);
        if (jukebox == null) {
            send(player, pos, RadioVolumeRule.DYNAMIC, "no_jukebox");
            return;
        }
        if (!isRadio(level, pos, jukebox)) {
            send(player, pos, RadioVolumeRule.DYNAMIC, "not_a_radio");
            return;
        }
        int volume = RadioVolumeSettings.get(jukebox);
        SESSIONS.open(player.getUUID(), level.dimension(), pos, now, volume);
        send(player, pos, volume, "");
    }

    public static void edit(ServerPlayer player, RadioTunePayloads.Edit edit) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = edit.pos();
        boolean blockEdit = RadioTunePayloads.VOLUME_OPTION.equals(edit.option());
        RadioTuneSessions.Session session = SESSIONS.get(player.getUUID(), level.dimension(), pos,
                level.getServer().getTickCount());
        int volume = session == null ? RadioVolumeRule.DYNAMIC : session.volume();
        boolean operator = player.hasPermissions(REQUIRED_PERMISSION);
        if (!mayEdit(operator, blockEdit, session != null)) {
            send(player, pos, volume, operator ? "no_jukebox" : "no_permission");
            return;
        }
        if (!blockEdit) {
            applyGlobal(player, edit, volume);
            return;
        }
        double requested = edit.value();
        if (!Double.isFinite(requested) || requested < 0.0 || requested > RadioVolumeRule.MAX
                || requested != Math.rint(requested) || !RadioVolumeRule.isOnGrid((int) requested)) {
            send(player, pos, volume, "invalid");
            return;
        }
        JukeboxBlockEntity jukebox = reachableJukebox(player, level, pos);
        if (jukebox == null || !isRadio(level, pos, jukebox)) {
            send(player, pos, volume, jukebox == null ? "no_jukebox" : "not_a_radio");
            return;
        }
        int updatedVolume = (int) requested;
        RadioVolumeSettings.set(jukebox, updatedVolume);
        SESSIONS.updateVolume(player.getUUID(), session, updatedVolume);
        RadioSync.onNeighborChanged(level, pos);
        send(player, pos, updatedVolume, "saved");
    }

    static boolean mayEdit(boolean operator, boolean blockEdit, boolean hasSession) {
        return operator && (!blockEdit || hasSession);
    }

    static boolean canReach(boolean loaded, Vec3 eye, Supplier<Vec3> worldCenter) {
        return loaded && eye.distanceToSqr(worldCenter.get()) <= REACH_SQUARED;
    }

    private static JukeboxBlockEntity reachableJukebox(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!canReach(level.isLoaded(pos), player.getEyePosition(),
                () -> SubLevelProjection.worldCenter(level, pos))) {
            return null;
        }
        // isLoaded alone can observe a ticket before the full chunk is available.
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        // A running radio already has a live block entity. Avoid unpacking pending block entities
        // in response to a request that may still be rejected.
        return chunk != null && chunk.getBlockEntities().get(pos) instanceof JukeboxBlockEntity jukebox
                && !jukebox.isRemoved() ? jukebox : null;
    }

    private static boolean isRadio(ServerLevel level, BlockPos pos, JukeboxBlockEntity jukebox) {
        return jukebox.getTheItem().isEmpty()
                && RadioState.get(level.dimension().location().toString(), pos).isPresent();
    }

    static void closeSession(UUID player) {
        SESSIONS.close(player);
    }

    static void removePlayer(UUID player) {
        SESSIONS.remove(player);
    }

    static void reset() {
        SESSIONS.clear();
    }

    private static void applyGlobal(ServerPlayer player, RadioTunePayloads.Edit edit, int volume) {
        double value = edit.value();
        boolean valid = switch (edit.option()) {
            case "radio_static" -> RadioTuning.validNoiseVolume(value);
            case "radio_end_voice_frequency" -> RadioTuning.validEndVoiceFrequency(value);
            case "radio_end_voice_volume" -> RadioTuning.validEndVoiceVolume(value);
            case "radio_acoustic_intensity" -> RadioTuning.validIntensity(value);
            default -> false;
        };
        if (!valid) {
            send(player, edit.pos(), volume, "invalid");
            return;
        }
        try {
            switch (edit.option()) {
                case "radio_static" -> RadioTuning.setReceptionNoiseVolume(value);
                case "radio_end_voice_frequency" -> RadioTuning.setEndVoiceFrequency(value);
                case "radio_end_voice_volume" -> RadioTuning.setEndVoiceVolume(value);
                case "radio_acoustic_intensity" -> RadioTuning.setAcousticIntensity(value);
                default -> throw new IllegalArgumentException("unknown radio option " + edit.option());
            }
        } catch (RuntimeException failure) {
            dimblend.radio.DimBlendRadio.LOGGER.error("Could not save radio option {}", edit.option(), failure);
            send(player, edit.pos(), volume, "save_failed");
            return;
        }
        send(player, edit.pos(), volume, "saved");
    }

    /** Sends the whole screen state, with {@code message} as a lang suffix ("" for none). */
    private static void send(ServerPlayer player, BlockPos pos, int volume, String message) {
        double[] globals = {
                RadioTuning.receptionNoiseVolume(),
                RadioTuning.endVoiceFrequency(),
                RadioTuning.endVoiceVolume(),
                RadioTuning.acousticIntensity()
        };
        PacketDistributor.sendToPlayer(player, new RadioTunePayloads.Snapshot(
                pos, volume, globals, player.hasPermissions(REQUIRED_PERMISSION), message));
    }

    private RadioTuneService() {
    }
}
