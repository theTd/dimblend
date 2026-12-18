package dimblend.experience.compat.simurail;

import dimblend.api.TrainBrakeService;
import dimblend.experience.Config;
import dimblend.experience.ModSounds;
import dimblend.experience.advancement.GuideAdvancements;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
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
     * Ender brake announcement volume (I22). 2.60 is <b>+8.30 dB</b> over unity linear gain
     * ({@code 20*log₁₀(2.60)}), which is <b>~4×</b> the ordinary {@code 0.65} the event carried
     * before batch 1205 ({@code 20*log₁₀(2.60/0.65) = +12.04 dB}). Batch 1205's javadoc presented
     * those two ratios as one statement; they are two different references, not one conversion:
     * +8.30 dB is measured against 1.0, the 4× factor against the old 0.65.
     *
     * <p>Batch 1207 downmixed {@code train_break_ender.ogg} to mono at the same −13.7 LUFS,
     * true peak −6.4 dBTP, so the 2.60 engine gain still has 6.4 dB of headroom in the file.</p>
     *
     * <p>Public because {@code TrainBrakeSoundEngineVolumeMixin} (client) caps the engine gain at
     * this same value: one constant, no second 2.60 to drift. It is a compile-time constant, so the
     * client mixin inlines it and never has to load this {@code dimblend.api}-implementing class.
     * vanilla {@code SoundEngine} clamps at 1.0, so the mixin is required — this constant alone
     * would only reach 1.0. The value itself lives in {@link GlobalTrainSoundSender#ENDER_VOLUME},
     * the api-free class both this service and {@link TrainDeadmanBrake} can call.</p>
     */
    public static final float ENDER_VOLUME = GlobalTrainSoundSender.ENDER_VOLUME;

    /** Called next to {@code TrainDeadmanBrake.register()} behind the same Simurail gate. */
    public static void register() {
        TrainBrakeService.register(new TrainBrakeServiceImpl());
    }

    @Override
    public boolean latch(ServerLevel level, UUID carriage) {
        boolean latched = TrainDeadmanBrake.latchConsist(level, carriage);
        if (latched) {
            // The chase breath cloud calls latch() when the train crosses it: unlock the
            // "Ender Brake" threat card for everyone in the level, idempotently.
            grantEnderBrakeCard(level);
        }
        return latched;
    }

    /**
     * The dragon finished a breath spray: the purple cloud is on the track. Every player in the
     * level unlocks the guide threat card "Ender Brake" ({@code guide/threats/end_ender_brake});
     * existing grants are a no-op.
     */
    @Override
    public void onDragonBreathSpray(ServerLevel level) {
        grantEnderBrakeCard(level);
    }

    private static void grantEnderBrakeCard(ServerLevel level) {
        if (level == null) {
            return;
        }
        ResourceLocation cardId = GuideAdvancements.id("guide/threats/end_ender_brake");
        for (ServerPlayer player : level.players()) {
            GuideAdvancements.grant(player, cardId);
        }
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
     * coupled in. {@code level.playSound} only reaches clients within the sound's linear range,
     * so this sends the packet to each player at their own position with a shared seed: every
     * client gets its own copy and everyone hears the same one-shot.</p>
     *
     * <p>That per-listener position is still a <b>static</b> source with vanilla linear
     * attenuation ({@code SoundEngine} uses {@code max(volume,1) × attenuationDistance}, i.e.
     * about 16 blocks at {@link #NORMAL_VOLUME}); a fast train walks out of it in a second or two.
     * This is acceptable for the coupling announcement (a short "clank" heard when the car couples
     * next to you) and is deliberately <b>not</b> how the ender brake is played any more — since
     * batch 1207 the ender brake goes through {@link GlobalTrainSoundSender} with
     * {@code Attenuation.NONE}.</p>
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
     * I22: the ender brake announcement, played once per latch rising edge — the Dragon Chase
     * ({@code TrainDeadmanBrake#latchConsist} when carriages newly enter the ender set) <b>and</b>
     * the unattended 8 s deadman latch ({@code TrainDeadmanBrake#onLevelTick}, only on the
     * unlatched → latched transition of a consist, batch 1207 item 16).
     *
     * <p>Deliberately <b>not</b> gated on speed: the train may already be stopped by the latch,
     * yet the debuff must still be audible. Uses the dedicated {@code ender_brake} event
     * ({@code train_break_ender.ogg}, mono since batch 1207) at the recorded pitch
     * {@link TrainSpeedGateMath#EMERGENCY_BRAKE_PITCH} (1.0), at {@link #ENDER_VOLUME} (2.60 =
     * +8.30 dB over 1.0, ~4× the old 0.65) so the latch announcement is unmistakably heavier than
     * the bogey's own ordinary brake edge sound.</p>
     *
     * <p>Batch 1207: no longer a per-listener {@code ClientboundSoundPacket} pinned to the
     * player's position. {@link GlobalTrainSoundSender} sends {@link GlobalTrainSoundPayload}
     * and the client plays it as {@code Attenuation.NONE}, {@code relative = true},
     * {@code x = y = z = 0} — a train running at 40 m/s can never walk out of the 41.6-block
     * linear range mid-sample again. The engine-side clamp is bypassed for this event only by
     * {@code TrainBrakeSoundEngineVolumeMixin} (it keys on the {@code ender_brake} registration
     * id, not on the instance class); the channel-level {@code AL_MAX_GAIN} raise is the existing
     * {@code TrainHornChannelGainMixin}.</p>
     */
    public static void playGlobalEnderBrakeSound(ServerLevel level) {
        GlobalTrainSoundSender.playEnderBrake(level);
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
