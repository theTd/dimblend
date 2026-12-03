package dimblend.radio.client;

import dimblend.radio.DimBlendRadio;
import dimblend.radio.RadioLiveSettings;
import dimblend.radio.RadioSignals;
import dimblend.radio.SubLevelProjection;
import dimblend.radio.acoustics.AcousticSurfaceKinds;
import dimblend.radio.mixin.client.SoundEngineAccessor;
import dimblend.radio.mixin.client.SoundManagerAccessor;
import dimblend.radio.net.ClientRadioState;
import dimblend.radio.net.RadioHelloPayload;
import dimblend.radio.net.RadioStatePayload;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server state selects the track; one local monotonic clock drives resume offsets and goggles.
 * That clock survives mute/device restarts and is discarded only when the play-through changes.
 * Every channel gets a unique PCM feed, even when several radios play the same file.
 *
 * <p>While the player stands on a Sable sub-level that has any jukebox, only that sub-level's
 * radios are received (see {@link SableRadioReception}); everywhere else every radio plays as
 * before. The decision is client-only and needs no protocol change.</p>
 */
@EventBusSubscriber(modid = DimBlendRadio.MODID, value = Dist.CLIENT)
public final class RadioController {
    /** 同一曲 PCM 常驻内存上限：5 首 × ~50MB = 250MB 封顶，LRU 淘汰。 */
    private static final int PCM_CACHE_MAX = 5;

    private record LiveKey(String dimension, BlockPos pos) {
    }

    private record Live(RadioInstance instance, RadioPlayback playback, RadioPcmFeed.Handle feed,
            float gain, float boost) {
    }

    private record CachedPcm(javax.sound.sampled.AudioFormat format, byte[] pcm, float boost) {
    }

    /** A radio that stopped or changed track; its channel still plays out the reverb and delayed direct sound. */
    private static final class Releasing {
        /** 源电台的 LiveKey：隔离判定要按它自己的 dimension/pos 找所属 Sable。 */
        final LiveKey key;
        final RadioInstance instance;
        final RadioPcmFeed.Handle feed;
        int ticksLeft = RELEASE_TICKS;

        Releasing(LiveKey key, RadioInstance instance, RadioPcmFeed.Handle feed) {
            this.key = key;
            this.instance = instance;
            this.feed = feed;
        }
    }

    /** Longest play-out: the 6 s reflection response plus the propagation delay, with margin. */
    private static final int RELEASE_TICKS = 7 * 20;

    private static final Map<LiveKey, Live> LIVE = new HashMap<>();
    private static final Map<LiveKey, RadioPlayback> PLAYBACKS = new HashMap<>();
    private static final List<Releasing> RELEASING = new ArrayList<>();
    // Held until the main-thread completion runs, not merely until IO finishes.
    private static final Map<LiveKey, Object> REQUESTS = new HashMap<>();
    private static final java.util.LinkedHashMap<String, CachedPcm> PCM_CACHE =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, CachedPcm> eldest) {
                    return size() > PCM_CACHE_MAX;
                }
            };

    /** 正在解码的 hash（IO 池内去重：同一曲只解一次，并发信号风暴不叠解码任务）。 */
    private static final java.util.Set<String> DECODING =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    private static boolean helloSent;
    private static final Map<String, Boolean> MISSING_WARNED = new HashMap<>();

    /** 客户端自增 tick：保持窗口只认这个序号，和雨天/掉刻/暂停无关。 */
    private static long clientTick;
    /** 本 tick 算出的接收面；scopeTick 保证同一 tick 只算一次、异步完成复用这一轮结果。 */
    private static ReceptionScope scope = ReceptionScope.OPEN;
    private static long scopeTick = Long.MIN_VALUE;
    /** 玩家所在的 Sable（跳跃/落地有 20 tick 保持窗口）；id 为 null = 不在任何 Sable 上。 */
    private static SableOnboardTracker.State onboard = SableOnboardTracker.State.EMPTY;
    /** 当前 ClientLevel / LocalPlayer 对象：换世界/重生就清空观察，从空重新开始。 */
    private static ClientLevel scopeLevel;
    private static LocalPlayer scopePlayer;
    /** 每 tick 至多一次唱片机扫描的 memo（reconcile 与异步完成共用）。 */
    private static long jukeboxTick = Long.MIN_VALUE;
    private static UUID jukeboxSubLevelId;
    private static boolean jukeboxPresent;
    /** 连接/会话代数：注销、清空时 +1，异步解码落地前比对，旧会话的请求复活不了。 */
    private static int session;

    /** A device/resource reload is an interruption, even if OpenAL had buffered the final seconds. */
    public static void onSoundReload() {
        RadioAcousticController.reset();
        RadioEndVoices.clear();
        LIVE.values().forEach(live -> live.feed().release());
        LIVE.clear();
        RELEASING.forEach(releasing -> releasing.feed.release());
        RELEASING.clear();
        REQUESTS.clear();
        // PLAYBACKS survives so the replacement channels resume without consulting gameTime.
    }

    /** Block materials follow tags: a datapack reload must not keep the old surface classes. */
    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        AcousticSurfaceKinds.clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        resetSession();
    }

    private static void resetSession() {
        stopAll();
        PLAYBACKS.clear();
        REQUESTS.clear();
        MISSING_WARNED.clear();
        ClientRadioState.clear();
        helloSent = false;
        session++;
        scopeLevel = null;
        scopePlayer = null;
        clearReception();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        clientTick++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            resetSession();
            return;
        }
        if (mc.level != scopeLevel || mc.player != scopePlayer) {
            scopeLevel = mc.level;
            scopePlayer = mc.player;
            clearReception(); // 换世界/重生：不沿用旧 Sable，从空重新观察
            REQUESTS.clear(); // 旧世界/旧玩家的解码落地一律作废，已解码缓存保留
        }
        ClientPacketListener connection = mc.getConnection();
        if (!helloSent && connection != null) {
            helloSent = true;
            sendHello(mc, connection);
        }
        // 只留当前维度：别的维度的删除广播收不到（见 ClientRadioState.retainDimension）
        ClientRadioState.retainDimension(mc.level.dimension().location().toString());
        long now = System.nanoTime();
        PLAYBACKS.values().forEach(playback -> playback.setPaused(mc.isPaused(), now));
        if (!mc.isPaused()) {
            reconcile(mc);
        }
        RadioAcousticController.tick(mc, LIVE.values().stream().map(Live::instance).toList(),
                RELEASING.stream().map(releasing -> releasing.instance).toList());
    }

    private static void sendHello(Minecraft mc, ClientPacketListener connection) {
        Util.ioPool().execute(() -> {
            try {
                RadioLibrary.scanNow();
                var catalog = RadioLibrary.catalogView();
                mc.execute(() -> {
                    if (!helloSent || mc.getConnection() != connection) {
                        return; // The scan belonged to a connection that has since closed.
                    }
                    try {
                        PacketDistributor.sendToServer(new RadioHelloPayload(catalog));
                        int tracks = catalog.values().stream().mapToInt(Map::size).sum();
                        DimBlendRadio.LOGGER.info("[radio] hello sent: {} stations, {} tracks", catalog.size(), tracks);
                    } catch (RuntimeException e) {
                        DimBlendRadio.LOGGER.warn("[radio] hello failed", e);
                    }
                });
            } catch (Exception e) {
                DimBlendRadio.LOGGER.warn("[radio] hello failed", e);
            }
        });
    }

    private static boolean matches(RadioPlayback playback, RadioStatePayload state) {
        return state != null && state.playing()
                && RadioAudibilityRules.validSignal(state.station(), state.side())
                && playback.matches(state.nonce(), state.trackHash(), state.startMillis());
    }

    private static RadioStatePayload stateOf(LiveKey key) {
        return ClientRadioState.view().get(new ClientRadioState.Key(key.dimension(), key.pos()));
    }

    private static void reconcile(Minecraft mc) {
        PLAYBACKS.entrySet().removeIf(e -> !matches(e.getValue(), stateOf(e.getKey())));
        if (RadioAudibility.categoryMuted(mc)) {
            stopAll(); // Keep the local clock: mute must not rewind a lagging server's track.
            return;
        }
        // 本轮唯一的接收面：LIVE、尾音、候选与异步复核都按这一个口径判定。
        ReceptionScope reception = currentScope(mc);
        tickReleasing(mc, reception);
        String dim = mc.level.dimension().location().toString();
        var it = LIVE.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            LiveKey key = entry.getKey();
            Live live = entry.getValue();
            var state = stateOf(key);
            boolean sameDimension = key.dimension().equals(dim);
            if (sameDimension && !reception.allowsSource(key.pos())) {
                // 隔离命中：先停通道再释放 PCM，立即硬停。不进 RELEASING、不记播完，已有尾音也不留。
                mc.getSoundManager().stop(live.instance());
                live.feed().release();
                it.remove();
                continue;
            }
            boolean active = mc.getSoundManager().isActive(live.instance());
            if (!matches(live.playback(), state) || !sameDimension
                    || live.instance().isStopped() || !active) {
                // Read-ahead alone is NOT completion. The channel must have ended too.
                if (!active) {
                    live.playback().channelEnded(live.feed().exhausted());
                    if (live.feed().exhausted() && live.playback().finished(System.nanoTime())
                            && matches(live.playback(), state)) {
                        // 本地播完且服务端仍指当前曲：进入静默等待，下一首起播见 [radio] playing
                        DimBlendRadio.LOGGER.info(
                                "[radio] local finished, waiting for server advance: pos={} hash={} nonce={} start={}",
                                key.pos(), shortHash(state.trackHash()), state.nonce(), state.startMillis());
                    }
                } else if (sameDimension && !live.instance().isStopped() && live.feed().endInput()) {
                    // Stopped or switched by the server: what still sounds in the room rings out,
                    // alongside the next track if one starts.
                    RELEASING.add(new Releasing(key, live.instance(), live.feed()));
                    it.remove();
                    continue;
                }
                mc.getSoundManager().stop(live.instance());
                live.feed().release();
                it.remove();
                continue;
            }
            int volume = state.volumePercent();
            float gain = PcmHeadroom.channelGain(volume, live.boost());
            if (gain != live.gain()) {
                live.instance().setVolume(gain);
                entry.setValue(new Live(live.instance(), live.playback(), live.feed(), gain, live.boost()));
            }
            // Every tick: above the track's headroom the gain stays put while the setting moves.
            RadioAcousticController.setVolume(live.instance(), volume / 100.0f);
            // Every tick too: a radio on a structure can carry it into another place.
            followReception(mc, key.pos(), live.feed());
        }
        for (var stateEntry : ClientRadioState.view().entrySet()) {
            var key = stateEntry.getKey();
            var state = stateEntry.getValue();
            if (!key.dimension().equals(dim) || !state.playing()
                    || !RadioAudibilityRules.validSignal(state.station(), state.side())) {
                continue;
            }
            LiveKey liveKey = new LiveKey(key.dimension(), key.pos());
            if (LIVE.containsKey(liveKey) || !reception.allowsSource(key.pos())) {
                continue; // 已经在播，或被隔离拦下：不建新通道
            }
            startInstance(mc, liveKey, state);
        }
    }

    /** The radio's reception where it stands now; End reception loads its voices on first use. */
    private static void followReception(Minecraft mc, BlockPos pos, RadioPcmFeed.Handle feed) {
        RadioReception reception = RadioReception.at(mc.level, pos);
        if (reception.voices && RadioLiveSettings.receptionNoiseVolume() > 0.0f
                && RadioLiveSettings.endVoiceFrequency() > 0.0f) {
            RadioEndVoices.prepare(mc);
        }
        if (feed.setReception(reception)) {
            DimBlendRadio.LOGGER.info("[radio] reception={} pos={} world={} dimension={}", reception, pos,
                    SubLevelProjection.worldCenter(mc.level, pos), mc.level.dimension().location());
        }
    }

    /** Local decoded duration and playhead used by goggles. Null until local playback is prepared. */
    public record Progress(double elapsedSeconds, double totalSeconds, boolean finished) {
    }

    public static Progress progress(RadioStatePayload state) {
        LiveKey key = new LiveKey(state.dimension().toString(), state.pos());
        RadioPlayback playback = PLAYBACKS.get(key);
        if (playback == null || !matches(playback, state)) {
            return null;
        }
        long now = System.nanoTime();
        playback.setPaused(Minecraft.getInstance().isPaused(), now);
        return new Progress(playback.position(now), playback.duration(), playback.finished(now));
    }

    /** Zero for missing, pending, finished or stopped playback, even if the server says playing. */
    public static float playingGain(RadioStatePayload state) {
        Live live = LIVE.get(new LiveKey(state.dimension().toString(), state.pos()));
        if (live == null || !matches(live.playback(), state) || live.instance().isStopped()
                || live.playback().finished(System.nanoTime())) {
            return 0;
        }
        Minecraft mc = Minecraft.getInstance();
        var engine = (SoundEngineAccessor) ((SoundManagerAccessor) mc.getSoundManager())
                .dimblend$radioSoundEngine();
        var channel = engine.dimblend$radioChannels().get(live.instance());
        if (channel == null || channel.isStopped()) {
            live.instance().setChannelPlaying(false);
            return 0;
        }
        // AL state must be queried on the sound executor, never directly on the client thread.
        // Sampling once per music tick adds at most a normal tick of takeover/release latency.
        channel.execute(source -> live.instance().setChannelPlaying(source.playing()));
        if (!live.instance().channelPlaying()) {
            return 0;
        }
        return engine.dimblend$radioVolume(live.instance())
                * mc.options.getSoundSourceVolume(net.minecraft.sounds.SoundSource.MASTER);
    }

    public static double audibleRange(RadioStatePayload state) {
        Live live = LIVE.get(new LiveKey(state.dimension().toString(), state.pos()));
        return live == null ? 0 : RadioAcousticController.audibleRange(live.instance());
    }

    private static void startInstance(Minecraft mc, LiveKey key, RadioStatePayload state) {
        RadioPlayback playback = PLAYBACKS.get(key);
        if (playback != null && playback.finished(System.nanoTime())) {
            // A "finished" playback while the server is still mid-track is a stale record
            // (e.g. from a startup-race offset), not a song that truly ended — drop it so the
            // fresh server-clock offset below can rebuild playback instead of latching silence
            // until the server advances the track. Tradeoff: if the local clock legitimately
            // finished but the server estimate lags, the tail replays once (seconds, self-terminating).
            double serverSeconds = Math.max(0, ClientRadioState.estimateServerNow(
                    new ClientRadioState.Key(key.dimension(), key.pos()), state) - state.startMillis()) / 1000.0;
            if (serverSeconds >= playback.duration()) {
                return;
            }
            PLAYBACKS.remove(key);
            playback = null;
        }
        if (REQUESTS.containsKey(key)) {
            return;
        }
        Path file = RadioLibrary.fileOf(state.trackHash());
        if (file == null) {
            warnMissing(state);
            return;
        }
        if (!DECODING.add(state.trackHash())) {
            return;
        }
        Object request = new Object();
        REQUESTS.put(key, request);
        var requestedLevel = mc.level;
        var requestedPlayer = mc.player;
        int requestedSession = session;
        long prepNanos = System.nanoTime();
        double prepSec = trackSecondsNow(mc, state);
        Util.ioPool().execute(() -> {
            CachedPcm decodedPcm = null;
            try {
                synchronized (PCM_CACHE) {
                    decodedPcm = PCM_CACHE.get(state.trackHash());
                }
                if (decodedPcm == null) {
                    if (java.nio.file.Files.size(file) > 64L << 20) {
                        throw new IllegalArgumentException("Encoded track exceeds 64 MiB");
                    }
                    RadioLibrary.Pcm decoded = RadioLibrary.decode(file);
                    if (decoded.data().length > 256L << 20) {
                        throw new IllegalArgumentException("Decoded track exceeds 256 MiB");
                    }
                    float boost = PcmHeadroom.applyMaxBoost(decoded.data(),
                            RadioSignals.MAX_VOLUME_PERCENT / 100.0f);
                    decodedPcm = new CachedPcm(decoded.format(), decoded.data(), boost);
                    synchronized (PCM_CACHE) {
                        PCM_CACHE.put(state.trackHash(), decodedPcm);
                    }
                }
            } catch (Exception e) {
                DimBlendRadio.LOGGER.warn("[radio] decode failed {}", file, e);
            } finally {
                DECODING.remove(state.trackHash());
            }
            CachedPcm pcm = decodedPcm;
            mc.execute(() -> {
                if (REQUESTS.get(key) != request) {
                    return; // disconnected/reconnected while decoding
                }
                try {
                    var current = stateOf(key);
                    if (pcm == null || mc.level != requestedLevel || mc.player != requestedPlayer
                            || session != requestedSession || current == null || !current.playing()
                            || !RadioAudibilityRules.validSignal(current.station(), current.side())
                            || current.nonce() != state.nonce() || current.startMillis() != state.startMillis()
                            || !current.trackHash().equals(state.trackHash())
                            || LIVE.containsKey(key) || mc.isPaused() || RadioAudibility.categoryMuted(mc)) {
                        return;
                    }
                    // 隔离状态可能在解码期间变化：创建 feed 前按当下最新接收面复核，不沿用提交 IO 时的旧 scope。
                    // currentScope 同一 tick 复用本轮结果，跨 tick 会重新观察车辆与最后唱片机（同 tick 序号计窗口）。
                    if (!currentScope(mc).allowsSource(key.pos())) {
                        return;
                    }
                    long now = System.nanoTime();
                    RadioPlayback local = PLAYBACKS.get(key);
                    boolean first = local == null || !matches(local, current);
                    if (first) {
                        double seconds = (double) pcm.pcm().length / pcm.format().getFrameSize()
                                / pcm.format().getSampleRate();
                        double offset = RadioStartOffset.offsetSec(prepSec,
                                prepSec + (now - prepNanos) / 1e9, null);
                        local = new RadioPlayback(state.nonce(), state.trackHash(), state.startMillis(),
                                seconds, offset, now);
                        PLAYBACKS.put(key, local);
                    }
                    // Re-check on completion: a decode queued before EOF may complete after it.
                    if (local.finished(now)) {
                        return;
                    }
                    double offset = local.position(now);
                    RadioPcmFeed.Handle feed = RadioPcmFeed.register(pcm.format(), pcm.pcm(), offset);
                    followReception(mc, key.pos(), feed);
                    int volume = current.volumePercent();
                    float gain = PcmHeadroom.channelGain(volume, pcm.boost());
                    RadioInstance instance = new RadioInstance(mc.level, key.pos(), feed.id(), gain);
                    RadioAcousticController.bind(mc, instance, feed, volume / 100.0f);
                    try {
                        mc.getSoundManager().play(instance);
                    } catch (RuntimeException e) {
                        feed.release();
                        throw e;
                    }
                    LIVE.put(key, new Live(instance, local, feed, gain, pcm.boost()));
                    DimBlendRadio.LOGGER.info("[radio] playing station={} pos={} hash={} nonce={} start={} offset={} duration={}",
                            current.station(), key.pos(), shortHash(state.trackHash()), state.nonce(), state.startMillis(), offset, local.duration());
                } finally {
                    REQUESTS.remove(key, request);
                }
            });
        });
    }

    /**
     * 此刻服务钟（RadioClock 毫秒）的曲内进度（秒）：serverNow（发包瞬间）+ 收包后本地真实流逝
     * 外推（{@link ClientRadioState#estimateServerNow}），掉刻不走慢、暂停双端同步冻结。
     */
    private static double trackSecondsNow(Minecraft mc, RadioStatePayload state) {
        var key = new ClientRadioState.Key(state.dimension().toString(), state.pos());
        long now = ClientRadioState.estimateServerNow(key, state);
        return Math.max(0.0, (now - state.startMillis()) / 1000.0);
    }

    /**
     * 缺文件只记日志（同 hash 只记一次）：提示位在护目镜弹窗（看唱片机即 RED 警示），
     * 不再刷聊天栏。
     */
    private static void warnMissing(RadioStatePayload state) {
        if (MISSING_WARNED.putIfAbsent(state.trackHash(), Boolean.TRUE) == null) {
            DimBlendRadio.LOGGER.warn(
                    "[radio] missing track {} for station {} — put the file in dimblend_radio/{}/",
                    state.trackHash(), state.station(), state.station());
        }
    }

    private static String shortHash(String hash) {
        return hash.length() <= 8 ? hash : hash.substring(0, 8);
    }

    /** Ends play-outs whose channel finished, or that ran past {@link #RELEASE_TICKS}; blocked ones stop at once. */
    private static void tickReleasing(Minecraft mc, ReceptionScope reception) {
        String dim = mc.level.dimension().location().toString();
        RELEASING.removeIf(releasing -> {
            if (releasing.key.dimension().equals(dim) && !reception.allowsSource(releasing.key.pos())) {
                // 已在播放的 6 秒混响尾音也必须立即硬停，否则隔离会被尾音击穿。
                mc.getSoundManager().stop(releasing.instance);
                releasing.feed.release();
                return true;
            }
            if (mc.getSoundManager().isActive(releasing.instance) && --releasing.ticksLeft > 0) {
                return false;
            }
            mc.getSoundManager().stop(releasing.instance);
            releasing.feed.release();
            return true;
        });
    }

    private static void stopAll() {
        RadioAcousticController.reset();
        Minecraft mc = Minecraft.getInstance();
        for (Releasing releasing : RELEASING) {
            mc.getSoundManager().stop(releasing.instance);
            releasing.feed.release();
        }
        RELEASING.clear();
        for (Live live : LIVE.values()) {
            try {
                if (!mc.getSoundManager().isActive(live.instance())) {
                    live.playback().channelEnded(live.feed().exhausted());
                }
                mc.getSoundManager().stop(live.instance());
            } finally {
                live.feed().release();
            }
        }
        LIVE.clear();
    }

    /**
     * 当下最新的接收面：同一 tick 复用（异步完成也看这一轮的结果）；跨 tick 重新观察一次，
     * 保持窗口仍以同一个自增 tick 序号计算。
     */
    private static ReceptionScope currentScope(Minecraft mc) {
        if (scopeTick != clientTick) {
            scope = resolveScope(mc);
            scopeTick = clientTick;
        }
        return scope;
    }

    /**
     * 本轮接收面：玩家 tracking/vehicle 子层级（带保持窗口）+ 该子层级有没有唱片机。
     * 未装 Sable 时整条链路退回「不限制」的旧路径。
     */
    private static ReceptionScope resolveScope(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            clearReception();
            return ReceptionScope.OPEN;
        }
        boolean sablePresent = sableLoaded();
        boolean eligible = mc.player.isAlive() && !mc.player.isSpectator();
        UUID observed = null;
        if (sablePresent && eligible) {
            // 接口口径（companion shim）：不绑定 ActiveSableCompanion 的协变重载。
            SubLevelAccess riding = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(mc.player);
            observed = riding == null ? null : riding.getUniqueId();
        }
        boolean previousInBounds = false;
        if (observed == null && sablePresent && onboard.id() != null) {
            previousInBounds = SableJukeboxProbe.containsPlayer(mc.level, onboard.id(), mc.player.position());
        }
        onboard = SableOnboardTracker.observe(onboard, clientTick, observed, previousInBounds, eligible);
        return new ReceptionScope(mc.level, onboard.id());
    }

    /** 换世界/重生/断线清空观察：不保留旧 Sable，也不保留旧唱片机扫描结果。 */
    private static void clearReception() {
        onboard = SableOnboardTracker.State.EMPTY;
        scope = ReceptionScope.OPEN;
        scopeTick = Long.MIN_VALUE;
        jukeboxTick = Long.MIN_VALUE;
        jukeboxSubLevelId = null;
        jukeboxPresent = false;
    }

    /** 未装 Sable 时 companion shim 全是 no-op；实现层类必须在这个判断之后才碰。 */
    private static boolean sableLoaded() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("sable");
    }

    /** 每 tick 至多扫一次：同一 tick 的异步复核与 reconcile 共用，下一轮 reconcile 才重扫。 */
    private static boolean hasJukeboxThisTick(Level level, UUID subLevelId) {
        if (jukeboxTick == clientTick && jukeboxSubLevelId != null
                && jukeboxSubLevelId.equals(subLevelId)) {
            return jukeboxPresent;
        }
        boolean present = SableJukeboxProbe.hasJukebox(level, subLevelId);
        jukeboxTick = clientTick;
        jukeboxSubLevelId = subLevelId;
        jukeboxPresent = present;
        return present;
    }

    /** 本轮接收面：玩家所在的 Sable 与它是否有唱片机（探测惰性求值，出现异源才扫）。 */
    private static final class ReceptionScope {
        static final ReceptionScope OPEN = new ReceptionScope(null, null);

        private final Level level;
        private final UUID playerSubLevelId;
        private boolean restrictedResolved;
        private boolean restricted;

        private ReceptionScope(Level level, UUID playerSubLevelId) {
            this.level = level;
            this.playerSubLevelId = playerSubLevelId;
        }

        /** 该声源是否放行：不在 Sable 上、或与玩家同 Sable 时直接放行；异源才查唱片机。 */
        boolean allowsSource(BlockPos pos) {
            if (this.playerSubLevelId == null) {
                return true;
            }
            UUID sourceSubLevelId = SubLevelProjection.subLevelId(this.level, pos);
            if (this.playerSubLevelId.equals(sourceSubLevelId)) {
                return true;
            }
            return !this.restricted();
        }

        private boolean restricted() {
            if (!this.restrictedResolved) {
                this.restrictedResolved = true;
                this.restricted = sableLoaded() && this.playerSubLevelId != null
                        && SableRadioReception.restricts(this.playerSubLevelId,
                                hasJukeboxThisTick(this.level, this.playerSubLevelId));
            }
            return this.restricted;
        }
    }

    private RadioController() {
    }
}
