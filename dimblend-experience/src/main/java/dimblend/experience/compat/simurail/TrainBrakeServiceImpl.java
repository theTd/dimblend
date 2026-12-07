package dimblend.experience.compat.simurail;

import dimblend.api.TrainBrakeService;
import dimblend.experience.Config;
import dimblend.experience.ModSounds;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * The ender brake of the Dragon Chase (requirements.md §3.4): forced brake + overloaded powertrain
 * + purple particles + whole-train brake announcement, latched on a whole consist.
 *
 * <p>This class is only the service adapter. The whole effect is the unattended brake's latch
 * ({@link TrainDeadmanBrake}), so the two features cannot drift apart: the same flag forces
 * {@code getBrakeStrength() == 1.0}, the same table forces the network impact, the same
 * {@code DeadmanLatchPayload} drives the client particles, and the brake sound pitch follows the
 * latch ({@code TrainSpeedGateMath.brakePitch}). Release is the unattended brake's own rule: any
 * raw redstone level change on the consist.
 *
 * <p>Registered at mod construction only when Simurail is present; the service then lives for the
 * process, and a server that never sees a chase never calls it.
 */
public final class TrainBrakeServiceImpl implements TrainBrakeService {

    /** Announcement volume of the chase brake car coupling (I21). */
    private static final float NORMAL_VOLUME = 0.5F;
    /**
     * Ender brake announcement volume (I22), batch 1205 item 17: 2.60 = +8.30 dB linear gain,
     * ~4× the ordinary 0.65 the event carried before. The remastered {@code train_break_ender.ogg}
     * is limited so this stays under −0.5 dBTP (see {@code build/audio-backup} measurements).
     *
     * <p>Public because {@code TrainBrakeSoundEngineVolumeMixin} (client) caps the engine gain at
     * this same value: one constant, no second 2.60 to drift. vanilla {@code SoundEngine}
     * clamps at 1.0, so the mixin is required — this constant alone would only reach 1.0.</p>
     */
    public static final float ENDER_VOLUME = 2.60F;

    /** Called next to {@code TrainDeadmanBrake.register()} behind the same Simurail gate. */
    public static void register() {
        TrainBrakeService.register(new TrainBrakeServiceImpl());
    }

    @Override
    public boolean latch(ServerLevel level, UUID carriage) {
        return TrainDeadmanBrake.latchConsist(level, carriage);
    }

    @Override
    public boolean isLatched(ServerLevel level, UUID carriage) {
        return TrainDeadmanBrake.isCarriageLatched(level, carriage);
    }

    /**
     * Generation token of the current ender latch on {@code carriage}, or 0 when it is not
     * ender-latched. This is the frozen {@code dimblend.api.TrainBrakeService#enderBrakeToken}
     * contract (the Dragon Chase's held breath curtain compares it so a second latch at the same
     * coordinates can never inherit the previous curtain).
     *
     * <p>Kept without {@code @Override} so this module still compiles when the core's default
     * method is merged in later; it overrides it as soon as the interface declares it.</p>
     */
    public long enderBrakeToken(ServerLevel level, UUID carriage) {
        return TrainDeadmanBrake.enderToken(level, carriage);
    }

    /**
     * One ordinary brake application heard by every player on the server (I21).
     *
     * <p>User decision of 2026-11-18: "whole map" is literally every online player in every
     * dimension ({@code existing_low_pitch_all_dims}), not only the players of the level the car
     * coupled in. {@code level.playSound} only reaches clients within the sound's linear range
     * (about 16 blocks), so this sends the packet to each player at their own position with a
     * shared seed: the volume does not fall off with distance and everyone hears the same
     * one-shot.</p>
     *
     * <p>Batch 1204: this is the <b>chase brake car coupling</b> announcement and keeps the
     * legacy {@code train_brake.ogg} through the dedicated {@code brake_car_couple} sound event;
     * the ordinary sustained brake sound now uses {@code train_brake} (the new
     * {@code train_break_normal.ogg}).</p>
     */
    @Override
    public void playGlobalNormalBrakeSound(ServerLevel level) {
        broadcast(level, ModSounds.BRAKE_CAR_COUPLE, NORMAL_VOLUME, TrainSpeedGateMath.NORMAL_BRAKE_PITCH);
    }

    /**
     * I22: the ender brake announcement, played exactly once per ender-latch rising edge
     * ({@link TrainDeadmanBrake#latchConsist} when carriages newly enter the ender set).
     *
     * <p>Deliberately <b>not</b> gated on speed: the train may already be stopped by the latch,
     * yet the debuff must still be audible. Uses the dedicated {@code ender_brake} event
     * ({@code train_break_ender.ogg}) at the recorded pitch
     * {@link TrainSpeedGateMath#EMERGENCY_BRAKE_PITCH} (1.0), at {@link #ENDER_VOLUME} (2.60,
     * ~4× and +8.3 dB over the old 0.65) so the latch announcement is unmistakably heavier than
     * the bogey's own ordinary brake edge sound. The engine-side clamp is bypassed for this
     * event only by {@code TrainBrakeSoundEngineVolumeMixin}; the channel-level
     * {@code AL_MAX_GAIN} raise is the existing {@code TrainHornChannelGainMixin}.</p>
     */
    public static void playGlobalEnderBrakeSound(ServerLevel level) {
        broadcast(level, ModSounds.ENDER_BRAKE, ENDER_VOLUME, TrainSpeedGateMath.EMERGENCY_BRAKE_PITCH);
    }

    /**
     * One announcement one-shot for the whole server, each listener's own position as the source
     * and a shared seed; config / missing sound gate applies.
     */
    private static void broadcast(ServerLevel level, DeferredHolder<SoundEvent, SoundEvent> sound,
                                  float volume, float pitch) {
        if (!Config.isLoaded() || !Config.TRAIN_SOUNDS.get()) {
            return;
        }
        if (sound == null || !sound.isBound()) {
            return;
        }
        long seed = level.getRandom().nextLong();
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.connection == null) {
                continue;
            }
            player.connection.send(new ClientboundSoundPacket(sound, SoundSource.BLOCKS,
                    player.getX(), player.getY(), player.getZ(), volume, pitch, seed));
        }
    }

    private TrainBrakeServiceImpl() {
    }
}
