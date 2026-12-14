package dimblend.experience.client.compat.createsabers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import dimblend.experience.compat.createsabers.SaberHumRules;
import dimblend.experience.compat.createsabers.SaberItemLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 光剑常亮嗡鸣的客户端管理器：每 tick 扫一遍 {@code ClientLevel#players()}，
 * 给「手里点亮着光剑、且在起播半径内」的玩家各维护一条 {@link SaberHumSound}。
 *
 * <p><b>为什么是客户端本地扫描而不是服务端广播</b>：嗡鸣是纯听觉装饰，服务端没有任何
 * 需要权威的状态；本地按「我看到的武器激活数据组件」算，点火/收刀即刻响应，零网络开销，
 * 也不会因为网络抖动出现「声音开关比模型慢半拍」。</p>
 *
 * <h2>扫描节奏</h2>
 * <ul>
 *   <li>本地玩家<b>每 tick</b> 扫（点火即响，滑条改动立刻生效）；</li>
 *   <li>其他玩家每 {@link #OTHER_PLAYER_SCAN_INTERVAL} tick 扫一次（{@code players()}
 *       在生存服通常只有几十个，且这里只做一次反射查询 ×2 手）；</li>
 *   <li>停播/淡出判定只在这些扫描点上做，所以别人的嗡鸣最多晚 5 tick 收尾——听不出来。</li>
 * </ul>
 *
 * <h2>闸门</h2>
 * <p>只在 {@code DimBlendClient.onClientSetup} 里、且 {@code create_sabers} 在场时挂到
 * {@code NeoForge.EVENT_BUS}（<b>不用 {@code @EventBusSubscriber}</b>：那个会在 mod 加载期
 * 无条件注册，{@code create_sabers} 缺席的安装里白白每 tick 空转）。</p>
 *
 * <p>{@code Minecraft#isPaused()} 时直接返回：暂停的客户端不会 tick
 * {@code TickableSoundInstance}（{@code SoundEngine#tick} 走 paused 分支），
 * 通道会原样保持播放，此时去改 map 只会在恢复时制造重复实例。</p>
 *
 * <h2>三条「缓存必须跟着引擎走」的清理（R1 审计 P1-1 / P2-1 / P2-2）</h2>
 * <ol>
 *   <li><b>音频引擎重载</b>（F3+T、切换音频设备）：{@code SoundEngine#reload} 先
 *       {@code destroy()} → {@code stopAll()} 清空 {@code tickingSounds}/{@code instanceToChannel}，
 *       我们的实例从此不再被 tick，却仍被 {@code ACTIVE} 当作「在播」——必须靠
 *       {@link #onSoundEngineLoad()}（{@code SoundEngineLoadEvent}，MOD 总线）整批作废。</li>
 *   <li><b>MASTER / PLAYERS 滑条为 0</b>：两条滑条各自都会让引擎侧通道消失，只是路径不同——
 *       {@code MASTER = 0} 时 {@code SoundEngine#play} 直接跳过注册（日志里是
 *       {@code "master volume was zero"}）；{@code PLAYERS = 0} 时通道已经注册过，
 *       下一次 {@code tickNonPaused} 会 {@code stop} 并把条目从 {@code instanceToChannel} 摘掉
 *       （{@code SoundEngine.java:326-328}）。两条路径之后我们的 {@code ACTIVE} 都是
 *       「看着在播、其实没通道」，所以静音时整批硬停并清缓存，音量一恢复下一 tick 就能重新起播。
 *       （{@code PLAYERS = 0} 那条路径引擎只摘 {@code instanceToChannel}、不清 {@code tickingSounds}，
 *       被停掉的实例仍会被 {@code tick()} 到；那是引擎侧的口子，外部 API 没有摘 {@code tickingSounds}
 *       的入口，我们能做的是不再持有它、并靠引擎重载与 {@link #stopAll} 收尾。）</li>
 *   <li><b>{@code play()} 之后注册失败</b>：引擎在「未知音效 / 空音效 / master 增益为 0 /
 *       {@code canPlaySound()} 为 false」时静默不注册，缓存下来的就是一条永远不出声的死句柄。
 *       现在每次起播都紧跟一次 {@code SoundManager#isActive} 核对（引擎在 {@code play}
 *       返回前已同步写入 {@code instanceToChannel}），失败则记 {@link #RETRY_COOLDOWN_TICKS}
 *       tick 退避后再试，既不缓存死句柄、也不会每 tick 砸一次 OpenAL。</li>
 * </ol>
 */
public final class SaberHumClient {

    /** 非本地玩家的扫描间隔（tick）。 */
    public static final int OTHER_PLAYER_SCAN_INTERVAL = 5;
    /** 起播失败后的退避 tick 数：非本地玩家的扫描间隔是 5，所以实际重试节奏约 10-15 tick。 */
    public static final int RETRY_COOLDOWN_TICKS = 10;

    private static final Map<UUID, SaberHumSound> ACTIVE = new HashMap<>();
    /** 起播被引擎拒绝后的下一个可尝试 tick（绝对值，来自 {@link #scanTick}）。 */
    private static final Map<UUID, Integer> RETRY_AFTER_TICK = new HashMap<>();
    private static ClientLevel trackedLevel;
    private static int scanTick;

    /** {@code ClientTickEvent.Post} 监听器本体。 */
    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer local = minecraft.player;
        if (level == null || local == null) {
            reset();
            return;
        }
        SoundManager soundManager = minecraft.getSoundManager();
        if (level != trackedLevel) {
            // 换维度 / 重新进档：旧关卡里的实例全部作废（SoundEngine 已随关卡切换清空通道）。
            stopAll(soundManager);
            trackedLevel = level;
        }
        if (minecraft.isPaused()) {
            return;
        }

        // 静音时必须整批硬停：MASTER = 0 时新起的 play() 会被 SoundEngine 静默丢弃（拿到死句柄），
        // PLAYERS = 0 时引擎会自己把通道从 instanceToChannel 摘掉；两种情况下留着 ACTIVE 都没有意义。
        // 硬停 + 清缓存是唯一能同时满足「静音期间不占通道」和「解除静音后一个 tick 就恢复」的写法。
        float masterVolume = minecraft.options.getSoundSourceVolume(SoundSource.MASTER);
        float playersVolume = minecraft.options.getSoundSourceVolume(SoundSource.PLAYERS);
        if (!SaberHumRules.isAudioOutputAudible(masterVolume, playersVolume)) {
            stopAll(soundManager);
            return;
        }

        boolean enabled = LinkedTransmitterDebugSettings.saberHumEnabled();
        double configVolume = LinkedTransmitterDebugSettings.saberHumVolume();
        boolean fullScan = (++scanTick % OTHER_PLAYER_SCAN_INTERVAL) == 0;

        Set<UUID> present = new HashSet<>();
        for (AbstractClientPlayer player : level.players()) {
            if (player == null || player.isRemoved() || !player.isAlive() || player.isSpectator()) {
                continue;
            }
            UUID playerId = player.getUUID();
            present.add(playerId);
            // 同维度死亡后立刻重生：UUID 不变、Player 实体换了新的。这里对本地/远程玩家都做
            // 身份核对，不受 fullScan 限制——旧实例追着一个已经不存在的实体放声。
            SaberHumSound current = ACTIVE.get(playerId);
            if (current != null && !current.matchesTarget(player)) {
                current.dimblend$stop();
                soundManager.stop(current);
                ACTIVE.remove(playerId);
                RETRY_AFTER_TICK.remove(playerId);
            }
            boolean isLocal = player == local;
            if (!isLocal && !fullScan) {
                continue;
            }
            scanPlayer(level, local, player, isLocal, enabled, configVolume, soundManager);
        }

        // 离开 players()（退出/死亡/换维度）的条目立刻硬停，不进淡出——那条通道已经没意义了。
        List<UUID> vanished = new ArrayList<>();
        for (UUID id : ACTIVE.keySet()) {
            if (!present.contains(id)) {
                vanished.add(id);
            }
        }
        for (UUID id : vanished) {
            SaberHumSound gone = ACTIVE.remove(id);
            if (gone != null) {
                gone.dimblend$stop();
                soundManager.stop(gone);
            }
            RETRY_AFTER_TICK.remove(id);
        }

        // 已自行停表（淡出到底 / 目标消失）的条目从 map 里剪掉。
        Iterator<Map.Entry<UUID, SaberHumSound>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().isStopped()) {
                iterator.remove();
            }
        }
    }

    private static void scanPlayer(ClientLevel level, LocalPlayer local, AbstractClientPlayer player,
            boolean isLocal, boolean enabled, double configVolume, SoundManager soundManager) {
        UUID playerId = player.getUUID();
        double distanceSq = isLocal ? 0.0D : player.distanceToSqr(local);
        int litHands = SaberItemLookup.countLitSaberHands(player);
        SaberHumSound existing = ACTIVE.get(playerId);
        boolean tracked = existing != null && !existing.isStopped();
        boolean keep = SaberHumRules.shouldKeepOrStart(tracked, distanceSq, litHands, enabled, configVolume);

        if (keep) {
            if (tracked) {
                // 淡出途中又亮了：撤销淡出，下一 tick 自然回升。
                existing.cancelFadeOut();
                return;
            }
            Integer retryAt = RETRY_AFTER_TICK.get(playerId);
            if (retryAt != null && scanTick < retryAt) {
                // 退避窗口里不再起播：引擎刚拒绝过，每 tick 重试只会白刷 OpenAL。
                return;
            }
            RETRY_AFTER_TICK.remove(playerId);
            SaberHumSound sound = new SaberHumSound(level, player);
            // 先 play 再核对注册：SoundEngine#play 在返回前已同步写 instanceToChannel，
            // 所以紧接着的 isActive 就是「这一条到底有没有进引擎」的权威答案。
            soundManager.play(sound);
            if (soundManager.isActive(sound)) {
                ACTIVE.put(playerId, sound);
            } else {
                sound.dimblend$stop();
                soundManager.stop(sound);
                RETRY_AFTER_TICK.put(playerId, scanTick + RETRY_COOLDOWN_TICKS);
            }
            return;
        }

        RETRY_AFTER_TICK.remove(playerId);
        if (tracked) {
            existing.requestFadeOut();
        }
    }

    /**
     * 音频引擎刚（重新）构造完：引擎侧通道表已由 {@code SoundEngine} 自己重建，
     * 我们缓存的实例一律作废。下一 tick 会给仍在范围内、仍亮着剑的玩家重新起播。
     *
     * <p>第一次触发发生在 {@code Minecraft} 构造期（{@code SoundEngine} 的构造器里
     * {@code ModLoader.postEvent(SoundEngineLoadEvent)}），此时 {@code ACTIVE} 必然是空的、
     * 也拿不到可靠的 {@code SoundManager}——所以这里<b>不碰</b> {@code Minecraft}。</p>
     */
    public static void onSoundEngineLoad() {
        stopAll(null);
    }

    /** 断线/回标题界面时由 {@code DimBlendClient} 的 logout 监听器调用。 */
    public static void reset() {
        stopAll(Minecraft.getInstance().getSoundManager());
        trackedLevel = null;
        scanTick = 0;
    }

    /**
     * 硬停并丢弃全部实例。
     *
     * <p>两个 stop 都要调：{@code dimblend$stop()} 只是把 {@code TickableSoundInstance} 的
     * {@code stopped} 标记置位（引擎下一次 {@code tickNonPaused} 才会看到），
     * {@code SoundManager#stop} 则立刻把底层 {@code Channel} 停掉。只做前者会白等一个
     * {@code tickNonPaused}，只做后者会留下一条 {@code isStopped() == false} 的僵尸实例让
     * {@link #scanPlayer} 以为「还在跟踪」而永不重启。</p>
     */
    private static void stopAll(SoundManager soundManager) {
        for (SaberHumSound sound : ACTIVE.values()) {
            if (sound == null) {
                continue;
            }
            sound.dimblend$stop();
            if (soundManager != null) {
                soundManager.stop(sound);
            }
        }
        ACTIVE.clear();
        RETRY_AFTER_TICK.clear();
    }

    private SaberHumClient() {
    }
}
