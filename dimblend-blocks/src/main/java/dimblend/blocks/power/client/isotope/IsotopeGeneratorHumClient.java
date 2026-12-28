package dimblend.blocks.power.client.isotope;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dimblend.blocks.power.PowerCompat;
import dimblend.blocks.power.isotope.IsotopeGeneratorBlock;
import dimblend.blocks.power.isotope.IsotopeGeneratorHumRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 同位素发电机嗡鸣的客户端管理器：每 tick 保留轻量检查、每 {@link #SCAN_INTERVAL} tick
 * 在本地玩家周围 {@link IsotopeGeneratorHumRules#SCAN_RADIUS} 格内扫一遍处于 {@code ACTIVE}
 * 的核心方块，按距离滞回维护每台发电机一条 {@link IsotopeGeneratorHumSound}。
 *
 * <p>声源坐标：核心方块中心经 {@link PowerCompat#projectToWorld} 投影到世界坐标（旋转维度/子层级
 * 也能落到玩家能听见的位置）。客户端读的是同步下来的 {@code ACTIVE} 方块属性与客户端方块状态，
 * 无需服务端广播。</p>
 *
 * <h2>声明的三条清理（与光剑嗡鸣同一套审计口径）</h2>
 * <ol>
 *   <li><b>音频引擎重载</b>（F3+T / 切换音频设备）：{@code SoundEngineLoadEvent}（MOD 总线）
 *       触发 {@link #onSoundEngineLoad()} 整批作废，下一 tick 重新起播；</li>
 *   <li><b>MASTER / BLOCKS 滑条为 0</b>：引擎侧通道消失，按 {@link IsotopeGeneratorHumRules#isAudioOutputAudible}
 *       整批硬停并清缓存，解除静音下一 tick 即可恢复；</li>
 *   <li><b>{@code play()} 之后注册失败</b>：紧跟 {@code SoundManager#isActive} 核对，失败则记
 *       {@link #RETRY_COOLDOWN_TICKS} tick 退避，不缓存死句柄。</li>
 * </ol>
 *
 * <p>{@code Minecraft#isPaused()} 时直接返回：暂停的客户端不会 tick {@code TickableSoundInstance}，
 * 此时改 map 只会在恢复时制造重复实例。{@code trackedLevel} 变化（换维度/重新进档）时整批硬停。</p>
 */
public final class IsotopeGeneratorHumClient {
    /** 附近方块扫描间隔（tick）：扫描立方体半径 19 共约 6 万次方块状态查询，5 tick 一次已足够。 */
    public static final int SCAN_INTERVAL = 5;
    /** 起播被引擎拒绝后的退避 tick 数。 */
    public static final int RETRY_COOLDOWN_TICKS = 10;

    private static final Map<Long, IsotopeGeneratorHumSound> ACTIVE = new HashMap<>();
    private static final Map<Long, Integer> RETRY_AFTER_TICK = new HashMap<>();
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
            stopAll(soundManager);
            trackedLevel = level;
        }
        if (minecraft.isPaused()) {
            return;
        }

        float masterVolume = minecraft.options.getSoundSourceVolume(SoundSource.MASTER);
        float blocksVolume = minecraft.options.getSoundSourceVolume(SoundSource.BLOCKS);
        if (!IsotopeGeneratorHumRules.isAudioOutputAudible(masterVolume, blocksVolume)) {
            stopAll(soundManager);
            return;
        }

        scanTick++;
        if ((scanTick % SCAN_INTERVAL) != 0) {
            pruneStopped();
            return;
        }

        Vec3 listener = local.position();
        double startSq = IsotopeGeneratorHumRules.START_RADIUS_SQ;
        double stopSq = IsotopeGeneratorHumRules.STOP_RADIUS_SQ;
        Set<Long> activeNearby = new HashSet<>();

        BlockPos center = local.blockPosition();
        int radius = IsotopeGeneratorHumRules.SCAN_RADIUS;
        int minY = Math.max(level.getMinBuildHeight(), center.getY() - radius);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + radius);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    if (!isActiveCore(level.getBlockState(cursor))) {
                        continue;
                    }
                    double distanceSq = listener.distanceToSqr(x + 0.5D, y + 0.5D, z + 0.5D);
                    if (distanceSq > stopSq) {
                        continue;
                    }
                    BlockPos pos = cursor.immutable();
                    long key = pos.asLong();
                    activeNearby.add(key);
                    IsotopeGeneratorHumSound existing = ACTIVE.get(key);
                    boolean tracked = existing != null && !existing.isStopped();
                    if (IsotopeGeneratorHumRules.shouldKeepOrStart(tracked, distanceSq, true)) {
                        if (tracked) {
                            existing.cancelFadeOut();
                            continue;
                        }
                        Integer retryAt = RETRY_AFTER_TICK.get(key);
                        if (retryAt != null && scanTick < retryAt) {
                            continue;
                        }
                        RETRY_AFTER_TICK.remove(key);
                        startSound(level, pos, key, soundManager);
                    } else if (tracked) {
                        // 处于 16..19 格滞回带：不新起，但已有声源保留播放。
                        existing.cancelFadeOut();
                    }
                }
            }
        }

        // 已跟踪但不在扫描结果里的（离开 19 格 / 不活跃了）：请求淡出；停表后由 pruneStopped 清掉。
        for (Map.Entry<Long, IsotopeGeneratorHumSound> entry : ACTIVE.entrySet()) {
            IsotopeGeneratorHumSound sound = entry.getValue();
            if (sound == null || sound.isStopped()) {
                continue;
            }
            if (!activeNearby.contains(entry.getKey())) {
                sound.requestFadeOut();
                RETRY_AFTER_TICK.remove(entry.getKey());
            }
        }
        pruneStopped();
    }

    private static boolean isActiveCore(BlockState state) {
        return state.getBlock() instanceof IsotopeGeneratorBlock
                && state.hasProperty(IsotopeGeneratorBlock.ACTIVE)
                && state.getValue(IsotopeGeneratorBlock.ACTIVE);
    }

    private static void startSound(ClientLevel level, BlockPos pos, long key, SoundManager soundManager) {
        Vec3 anchor = PowerCompat.projectToWorld(level, Vec3.atCenterOf(pos));
        if (anchor == null) {
            anchor = Vec3.atCenterOf(pos);
        }
        IsotopeGeneratorHumSound sound = new IsotopeGeneratorHumSound(level, pos, anchor);
        soundManager.play(sound);
        if (soundManager.isActive(sound)) {
            ACTIVE.put(key, sound);
        } else {
            sound.dimblend$stop();
            soundManager.stop(sound);
            RETRY_AFTER_TICK.put(key, scanTick + RETRY_COOLDOWN_TICKS);
        }
    }

    private static void pruneStopped() {
        Iterator<Map.Entry<Long, IsotopeGeneratorHumSound>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, IsotopeGeneratorHumSound> entry = iterator.next();
            IsotopeGeneratorHumSound sound = entry.getValue();
            if (sound == null || sound.isStopped()) {
                iterator.remove();
                RETRY_AFTER_TICK.remove(entry.getKey());
            }
        }
    }

    /**
     * 音频引擎刚（重新）构造完：引擎侧通道表已重建，缓存的实例一律作废，下一轮扫描重新起播。
     * 第一次触发发生在 {@code Minecraft} 构造期（此时拿不到可靠的 SoundManager），故只清缓存不碰 Minecraft。
     */
    public static void onSoundEngineLoad() {
        stopAll(null);
    }

    /** 断线 / 回标题界面时由 {@code PowerClient} 的登出监听器调用。 */
    public static void reset() {
        stopAll(Minecraft.getInstance().getSoundManager());
        trackedLevel = null;
        scanTick = 0;
    }

    /** 硬停并丢弃全部实例：两个 stop 都调，既立刻停通道又清 stopped 标记防僵尸条目。 */
    private static void stopAll(SoundManager soundManager) {
        for (IsotopeGeneratorHumSound sound : ACTIVE.values()) {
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

    /** 供单测/调试：当前跟踪的声源数量。 */
    public static int trackedCount() {
        return ACTIVE.size();
    }

    /** 供单测/调试：当前正在跟踪的声源位置列表。 */
    public static List<BlockPos> trackedPositions() {
        List<BlockPos> positions = new ArrayList<>(ACTIVE.size());
        for (long key : ACTIVE.keySet()) {
            positions.add(BlockPos.of(key));
        }
        return positions;
    }

    private IsotopeGeneratorHumClient() {
    }
}