package dimblend.experience.client;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.simurail.GlobalTrainSoundPayload;
import dimblend.experience.compat.simurail.TrainBrakeSoundPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 普通列车刹车持续声的客户端收件人（批次 1204 · 需求 6），以及全服无衰减一次性播报的
 * 客户端播放入口（批次 1207 · 条目 16）。
 *
 * <p>服务端在真实施闸沿发一个 START（新单调 epoch，最多 48 条车架声源），在松闸 /
 * 低于 2 m/s / <b>被锁存</b>（无人值守 8 s 宽限或龙追末影）/ 声音开关关闭 / 来源失效时
 * 发同一 epoch 的 STOP。客户端：</p>
 * <ul>
 * <li>按 epoch 建表，一个 epoch 一组 {@link TrainBrakeSoundInstance}（每车架一条，带
 * 1 秒（{@link TrainBrakeSoundInstance#FADE_TICKS} tick）线性淡出）；</li>
 * <li>STOP 只按 epoch 查找，旧 token 的 STOP 停不掉新 token，重复投递幂等；</li>
 * <li>自然播完的实例从表里移除但绝不重播——重复 START 同 epoch 被忽略；</li>
 * <li>换维度 / 退服 / 换 ClientLevel 立即清空并 stop 全部实例（玩家离维后不会补听到
 * 历史 one-shot，后进入范围者也不补播）。</li>
 * <li>{@link #playGlobal} 走的是另一条路（{@code GlobalTrainSoundPayload}）：
 * {@code Attenuation.NONE} + 听者相对的 5 秒 one-shot，同样在换维度/退服时一并停掉。</li>
 * </ul>
 */
public final class TrainBrakeSoundClient {

    private static final Map<Long, List<TrainBrakeSoundInstance>> ACTIVE = new HashMap<>();
    /**
     * 全服无衰减播报的存活实例（批次 1207 · 条目 16）。它们不属于任何 epoch，但同样要在
     * 换维度/退服时停掉：一个贴在耳朵上的 5 秒 one-shot 不该跟着玩家跨世界继续响。
     */
    private static final List<SimpleSoundInstance> GLOBALS = new ArrayList<>();
    private static ClientLevel activeLevel;

    /** Packet sink. Installed by {@code DimBlendClient}; safe on the client thread via enqueueWork. */
    public static void apply(TrainBrakeSoundPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !level.dimension().equals(payload.dim())) {
            return; // not our dimension (yet): a later join never replays a one-shot
        }
        if (payload.action() == TrainBrakeSoundPayload.Action.START) {
            start(mc, level, payload);
        } else {
            stopEpoch(payload.epoch());
        }
    }

    /**
     * Batch 1207 item 16: one whole-server, <b>non-attenuated</b>, listener-relative one-shot
     * (the ender brake announcement).
     *
     * <p>The instance is deliberately built where the sound can never be left behind by a moving
     * train: {@code Attenuation.NONE} (vanilla {@code SoundEngine} then calls
     * {@code Channel#disableAttenuation()}, i.e. {@code AL_DISTANCE_MODEL = AL_NONE}),
     * {@code relative = true} ({@code AL_SOURCE_RELATIVE = 1}) and {@code x = y = z = 0}, i.e.
     * exactly at the listener's ear. No distance, no panning, no dimension: the 5.011 s sample
     * plays whole even at 40 m/s, which the old per-listener
     * {@code ClientboundSoundPacket} could not do (its source was pinned to the position the
     * player happened to stand at when the packet was sent, and vanilla linear attenuation cut
     * out at {@code max(volume,1) * 16 = 41.6} blocks, about 1–2 s at train speed).</p>
     *
     * <p>Volume is still the same constant the server asked for ({@code 2.60}), and the instance's
     * location is the registered {@code ender_brake} id, so
     * {@code TrainBrakeSoundEngineVolumeMixin} (which keys on {@code SoundInstance#getLocation()},
     * not on the instance class) still lifts vanilla's 1.0 clamp and
     * {@code TrainHornChannelGainMixin} still raises {@code AL_MAX_GAIN}. A plain
     * {@code SimpleSoundInstance} is enough precisely because both predicates are id/volume based.</p>
     */
    public static void playGlobal(GlobalTrainSoundPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return; // not in a world: a later join never replays a one-shot
        }
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.get(payload.soundId());
        if (event == null) {
            return; // unknown id (missing mod / typo): stay silent instead of warning per packet
        }
        SimpleSoundInstance sound = new SimpleSoundInstance(
                event.getLocation(), SoundSource.BLOCKS, payload.volume(), payload.pitch(),
                SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
        mc.getSoundManager().play(sound);
        GLOBALS.add(sound);
    }

    private static void start(Minecraft mc, ClientLevel level, TrainBrakeSoundPayload payload) {
        if (ACTIVE.containsKey(payload.epoch())) {
            return; // duplicate START: keep the first set, never restart the waveform
        }
        if (payload.sources().isEmpty()) {
            return; // no locatable source: create no sound
        }
        List<TrainBrakeSoundInstance> sounds = new ArrayList<>(payload.sources().size());
        for (TrainBrakeSoundPayload.Source source : payload.sources()) {
            TrainBrakeSoundInstance sound = new TrainBrakeSoundInstance(level, source);
            sounds.add(sound);
            mc.getSoundManager().play(sound);
        }
        ACTIVE.put(payload.epoch(), sounds);
    }

    private static void stopEpoch(long epoch) {
        List<TrainBrakeSoundInstance> sounds = ACTIVE.remove(epoch);
        if (sounds == null) {
            return; // stale STOP for an epoch we never started (or already finished)
        }
        for (TrainBrakeSoundInstance sound : sounds) {
            sound.fadeOut();
        }
    }

    private static void syncLevel(ClientLevel level) {
        if (level == activeLevel) {
            return;
        }
        reset();
        activeLevel = level;
    }

    /** Stops every tracked instance immediately; dimension change / disconnect only. */
    public static void reset() {
        Minecraft mc = Minecraft.getInstance();
        for (List<TrainBrakeSoundInstance> sounds : ACTIVE.values()) {
            for (TrainBrakeSoundInstance sound : sounds) {
                sound.stopNow();
                mc.getSoundManager().stop(sound);
            }
        }
        ACTIVE.clear();
        for (SimpleSoundInstance sound : GLOBALS) {
            mc.getSoundManager().stop(sound);
        }
        GLOBALS.clear();
    }

    @EventBusSubscriber(modid = DimBlend.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
    public static final class Lifecycle {
        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            syncLevel(mc.level);
            if (activeLevel == null) {
                return;
            }
            // Naturally finished instances carry no delete timer; isActive goes false when the
            // channel ends, so drop them without ever re-playing. Fading instances are already
            // detached from the table and finish inside the sound engine.
            ACTIVE.values().removeIf(sounds -> {
                sounds.removeIf(sound -> sound.isStopped() || !mc.getSoundManager().isActive(sound));
                return sounds.isEmpty();
            });
            GLOBALS.removeIf(sound -> !mc.getSoundManager().isActive(sound));
        }
    }

    private TrainBrakeSoundClient() {
    }
}
