package dimblend.experience.client.compat.firefighting;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import dimblend.api.WorldPositions;
import dimblend.experience.compat.firefighting.WaterIntakeVoidAccess;
import dimblend.experience.compat.firefighting.WaterIntakeVoidRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * 虚空超频抽水机的客户端表现：紫色 ReversePortal 粒子 + 循环嗡鸣。
 *
 * <p>进这里的唯一入口是 {@code WaterIntakeVoidMixin} 的 {@code tick} HEAD 客户端分支，
 * 所以只有装了 createfirefightingadd 且真的有一台抽水机才可能触达本类。</p>
 *
 * <h2>坐标必须先过 {@link WorldPositions#projectToWorld}</h2>
 * <p>列车上的机器（{@code integration.sable.SableWaterIntakeBlockEntity}）方块坐标在 plot 空间里，
 * 直接用会让粒子与声源落在几十万格外。所以<b>起点与方向都要投影</b>，而且取样的两点都落在
 * <b>本机自己的那一格体素内部</b>：{@code center = project(格中心)}、
 * {@code tip = project(格中心沿出口面推 0.1 格)}、{@code worldDir = normalize(tip - center)}。
 * 这样地面上的机器退化成原坐标（投影是恒等），而任意朝向的 Sable 车体上都拿到世界空间里
 * 正确的喷射方向——只投影起点、不投影方向的老写法会让车体转到 90° 时粒子横着飞。</p>
 *
 * <p><b>第二点绝不能取 {@code pos.relative(outFace)}（R2 P2-3）。</b>那是邻格中心，已经跨出了
 * 本机所在的那一格，也就可能跨出 plot 边界：投影要么落到另一块子层级上（方向瞬间乱指），
 * 要么因为"这点不在任何 plot 里"退回原坐标（方向坍缩成 0）。0.1 格仍在同一体素内，
 * 两点必然同属一个 plot，于是投影在任意 3D 旋转（含 Sable 车体的 roll/pitch）下都精确。
 * 核心模组缺席时退回原坐标。</p>
 *
 * <h2>死键必须自己走掉（R2 P2-4）</h2>
 * <p>{@link #ACTIVE} 与 {@link #RETRY_AFTER_TICK} 都以 {@code BlockEntity} 为键，而两个表只在
 * "这个 BE 自己的 {@code tick} 被调过"或"整批作废"时才收缩。于是三件事会把死键留下：
 * 玩家把机器拆了、所在区块卸载了、机器被 {@code /setblock} 换掉了——从那一刻起它的
 * {@code tick} 再也不会来，一条循环声道就永远挂在引擎里（还占着 BLOCKS 通道）。
 * {@link #pruneInactive()} 由 {@code DimBlendClient} 的 {@code ClientTickEvent.Post} 监听器
 * 每 20 tick 调一次，按"BE 已移除 / BE 的关卡不是当前关卡 / 实例已停表"三条清表并清槽位；
 * 两张表都空时直接返回，正常世界里这个检查的成本是两次 {@code isEmpty()}。</p>
 *
 * <h2>嗡鸣的三条"缓存必须跟着引擎走"（R4 P1-2）</h2>
 * <ol>
 *   <li><b>音频引擎重载</b>（{@code F3+T}、切换音频设备）：{@code SoundEngine#reload} 先
 *       {@code destroy()} → {@code stopAll()} 清空 {@code tickingSounds}/{@code instanceToChannel}，
 *       我们的实例从此不再被 tick，却仍被当成"在播"——必须靠 {@link #onSoundEngineLoad()}
 *       （{@code SoundEngineLoadEvent}，MOD 总线）整批作废，下一 tick 重新起播。</li>
 *   <li><b>{@code MASTER} / {@code BLOCKS} 滑条为 0</b>：两条滑条各自都会让引擎侧通道消失
 *       （{@code MASTER = 0} 时 {@code play} 直接跳过注册；{@code BLOCKS = 0} 时下一次
 *       {@code tickNonPaused} 把通道停掉并从 {@code instanceToChannel} 摘掉）。静音时整批硬停
 *       并清缓存，音量一恢复下一 tick 就能重新起播。</li>
 *   <li><b>{@code play()} 之后注册失败</b>：引擎在未知音效 / 空音效 / master 增益为 0 时静默
 *       不注册，缓存下来就是一条永远不出声的死句柄。现在每次起播都紧跟一次
 *       {@code SoundManager#isActive} 核对（引擎在 {@code play} 返回前已同步写入
 *       {@code instanceToChannel}），失败则按 {@link WaterIntakeVoidRules#HUM_RETRY_COOLDOWN_TICKS}
 *       退避后再试，既不缓存死句柄、也不会每 tick 砸一次 OpenAL。</li>
 * </ol>
 *
 * <p>实例既挂在 BE 自己的 {@link WaterIntakeVoidAccess} 槽位上（跟着 BE 走，不跨存档泄漏），
 * 也在本类的 {@link #ACTIVE} 表里登记一份——后者是"整批作废"唯一能触达全部实例的入口：
 * {@link #onSoundEngineLoad()} 与 {@link #reset()} 遍历它，同时把每个 BE 的槽位清成
 * {@code null}，于是不会留下"表清了、BE 还攥着一条尸体"的半截状态。</p>
 */
public final class WaterIntakeVoidClient {

    /** portal 粒子每拍从四个水平面各吸一颗进来（共 4 颗）。 */
    private static final Direction[] PORTAL_SIDES = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    /** 喷空气时每拍补几颗水花。 */
    private static final int SPLASH_PARTICLES = 2;

    /** 输出面中心再往外挪一点（0.55 格），粒子才不埋在方块表面里。 */
    private static final double SPRAY_OFFSET = 0.55D;

    /** 求方向时，第二个取样点沿出口面推多远（格）。必须 &lt; 0.5，两点才同在一个体素里。 */
    private static final double DIRECTION_TIP_OFFSET = 0.1D;

    /** 死键清扫周期（tick）。20 tick = 1 s，肉眼看不到滞后，成本可忽略。 */
    private static final int PRUNE_INTERVAL_TICKS = 20;

    /** 粒子距离闸门（格）：超出就整段跳过，省掉 addParticle 的排队。 */
    private static final double PARTICLE_RANGE = 64.0D;

    /** 在播的循环声，按 BE 索引。BE 没重写 equals，所以这是恒等语义。 */
    private static final Map<BlockEntity, WaterIntakeVoidHum> ACTIVE = new HashMap<>();

    /** 起播被引擎拒绝后的下一个可尝试时刻（{@code ClientLevel#getGameTime()} 口径）。 */
    private static final Map<BlockEntity, Long> RETRY_AFTER_TICK = new HashMap<>();

    private static ClientLevel trackedLevel;

    /** 死键清扫的节拍器，只给 {@link #pruneInactive()} 用。 */
    private static int pruneTicks;

    /** Sable 子层级上生成、需要每 tick 按最新位姿重新投影的 ReversePortal 粒子上限。 */
    private static final int MAX_TRACKED_PORTAL_PARTICLES = 512;

    private static final List<TrackedPortalParticle> TRACKED_PORTAL_PARTICLES = new ArrayList<>();

    /** 一个跟随 Sable 子层级位姿的 ReversePortal 粒子（弱引用粒子本体，死了直接剔除）。 */
    private static final class TrackedPortalParticle {

        private final WeakReference<Particle> particle;
        private final ClientLevel level;
        private final BlockPos pos;
        private final BlockState blockState;
        private final WaterIntakeVoidRules.PortalLocalTrajectory trajectory;
        private final int lifetime;
        private int step;

        private TrackedPortalParticle(Particle particle, ClientLevel level, BlockPos pos, BlockState blockState,
                WaterIntakeVoidRules.PortalLocalTrajectory trajectory, int lifetime) {
            this.particle = new WeakReference<>(particle);
            this.level = level;
            this.pos = pos;
            this.blockState = blockState;
            this.trajectory = trajectory;
            this.lifetime = lifetime;
        }
    }

    /**
     * 每 tick 由 mixin 调用（仅客户端）。
     *
     * @param be        抽水机 BE
     * @param outFace   输出面朝向（{@code facing.getOpposite()}）；取不到时为 {@code null}
     * @param overdrive 服务端同步的虚空超频位
     * @param spraying  服务端同步的"喷空气"位
     * @param tick      BE 自己的单调 tick 计数（只用来给粒子分频）
     */
    public static void tick(BlockEntity be, Direction outFace, boolean overdrive, boolean spraying, int tick) {
        if (!(be.getLevel() instanceof ClientLevel level) || !(be instanceof WaterIntakeVoidAccess access)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        SoundManager soundManager = minecraft.getSoundManager();
        if (level != trackedLevel) {
            // 换维度 / 重新进档：旧关卡里的实例全部作废（SoundEngine 已随关卡切换清空通道）。
            stopAll(soundManager);
            clearTrackedPortalParticles();
            trackedLevel = level;
        }

        Vec3 anchor = anchorOf(level, be.getBlockPos());
        double distanceSquared = minecraft.player == null
                ? Double.MAX_VALUE
                : minecraft.player.distanceToSqr(anchor);

        maintainHum(access, level, be, anchor, overdrive, distanceSquared, soundManager, minecraft, level.getGameTime());

        if (!overdrive || distanceSquared > PARTICLE_RANGE * PARTICLE_RANGE) {
            return;
        }
        if (!WaterIntakeVoidRules.needsClientEffect(tick)) {
            return;
        }
        spawnParticles(level, be.getBlockPos(), outFace, spraying);
    }

    private static void maintainHum(WaterIntakeVoidAccess access, ClientLevel level, BlockEntity be, Vec3 anchor,
            boolean overdrive, double distanceSquared, SoundManager soundManager, Minecraft minecraft, long gameTime) {
        boolean audible = WaterIntakeVoidRules.isAudioOutputAudible(
                minecraft.options.getSoundSourceVolume(SoundSource.MASTER),
                minecraft.options.getSoundSourceVolume(SoundSource.BLOCKS));
        if (!audible) {
            // 静音时连"保持"都没有意义：引擎侧的通道已经/即将消失，硬停并清缓存，
            // 音量一恢复下一 tick 就能重新起播（而不是攥着一堆不出声的死句柄）。
            stopAll(soundManager);
            return;
        }

        WaterIntakeVoidHum hum = access.dimblend$voidHum() instanceof WaterIntakeVoidHum existing ? existing : null;
        if (hum != null && (hum.dimblend$isFinished()
                || hum.dimblend$expectedLevel() != level
                || hum.dimblend$target() != be)) {
            drop(be, hum, soundManager);
            hum = null;
        }
        boolean tracked = hum != null;
        if (!WaterIntakeVoidRules.shouldTrackHum(tracked, overdrive, distanceSquared)) {
            if (tracked) {
                // 走出 19 格 / 退出超频：淡出，音量落到静音阈值以下由实例自己停表，
                // 管理器下一 tick 在顶上那条 finished 判定里回收。
                hum.requestFadeOut();
            } else if (!overdrive) {
                RETRY_AFTER_TICK.remove(be);
            }
            return;
        }
        if (tracked) {
            // 列车在动：声源每 tick 跟着机器走；淡出途中又进圈就撤销淡出。
            hum.dimblend$moveTo(anchor);
            hum.cancelFadeOut();
            return;
        }
        Long retryAt = RETRY_AFTER_TICK.get(be);
        if (retryAt != null && gameTime < retryAt) {
            // 退避窗口里不再起播：引擎刚拒绝过，每 tick 重试只会白刷 OpenAL。
            return;
        }
        RETRY_AFTER_TICK.remove(be);
        WaterIntakeVoidHum started = new WaterIntakeVoidHum(level, be, anchor);
        // 先 play 再核对注册，最后才缓存：SoundEngine#play 在返回前已同步写 instanceToChannel，
        // 所以紧接着的 isActive 就是"这一条到底有没有进引擎"的权威答案。
        soundManager.play(started);
        if (soundManager.isActive(started)) {
            ACTIVE.put(be, started);
            access.dimblend$setVoidHum(started);
        } else {
            started.dimblend$stop();
            soundManager.stop(started);
            RETRY_AFTER_TICK.put(be, gameTime + WaterIntakeVoidRules.HUM_RETRY_COOLDOWN_TICKS);
        }
    }

    /** 硬停一条实例并把它从两个表里摘掉，同时清空 BE 的槽位。 */
    private static void drop(BlockEntity be, WaterIntakeVoidHum hum, SoundManager soundManager) {
        if (hum != null) {
            hum.dimblend$stop();
            if (soundManager != null) {
                soundManager.stop(hum);
            }
        }
        ACTIVE.remove(be);
        RETRY_AFTER_TICK.remove(be);
        if (be instanceof WaterIntakeVoidAccess access && access.dimblend$voidHum() == hum) {
            access.dimblend$setVoidHum(null);
        }
    }

    /**
     * 音频引擎刚（重新）构造完：引擎侧通道表已由 {@code SoundEngine} 自己重建，我们缓存的实例
     * 一律作废。下一 tick 会给仍在范围内、仍在超频的机器重新起播。
     *
     * <p>第一次触发发生在 {@code Minecraft} 构造期（{@code SoundEngine} 的构造器里
     * {@code ModLoader.postEvent(SoundEngineLoadEvent)}），此时 {@link #ACTIVE} 必然是空的、
     * 也拿不到可靠的 {@code SoundManager}——所以这里<b>不碰</b> {@code Minecraft}。</p>
     */
    public static void onSoundEngineLoad() {
        stopAll(null);
        trackedLevel = null;
    }

    /** 断线/回标题界面时由 {@code DimBlendClient} 的 logout 监听器调用。 */
    public static void reset() {
        stopAll(Minecraft.getInstance().getSoundManager());
        clearTrackedPortalParticles();
        trackedLevel = null;
    }

    /** 移除所有已跟踪的粒子本体再清表：零速度粒子若只从表里删掉会永远冻在世界空间里。 */
    private static void clearTrackedPortalParticles() {
        for (TrackedPortalParticle tracked : TRACKED_PORTAL_PARTICLES) {
            Particle particle = tracked.particle.get();
            if (particle != null) {
                particle.remove();
            }
        }
        TRACKED_PORTAL_PARTICLES.clear();
    }

    /**
     * 独立于机器 tick 的死键清扫（R2 P2-4）。
     *
     * <p>拆掉、换掉、或所在区块被卸载的 BE 不会再来调 {@link #tick}，两张表里的键于是永远留着；
     * 一条循环声道也就永远挂在引擎的 {@code tickingSounds} 里占着 BLOCKS 通道。这里按
     * "BE 已移除（区块卸载时 {@code LevelChunk#clearAllBlockEntities} 会替它置位）/
     * BE 的关卡不是当前关卡 / 实例已停表 / 实例绑的是别的关卡"四条剪掉，并顺手清 BE 的槽位——
     * 留着一条 stopped 实例会让 {@link #maintainHum} 以为"还在跟踪"而永不重启。</p>
     *
     * <p>由 {@code DimBlendClient} 在 {@code createfirefightingadd} 在场时挂上的
     * {@code ClientTickEvent.Post} 监听器每 tick 调一次；内部自己按
     * {@link #PRUNE_INTERVAL_TICKS} 节流，两张表都空时直接返回——正常世界里这个检查的成本
     * 就是两次 {@code isEmpty()}。</p>
     */
    public static void pruneInactive() {
        // 粒子位姿必须每 tick 跟一次（不能被下面的清扫节流挡住）；列表空时只做一次 isEmpty。
        tickTrackedPortalParticles();
        if (ACTIVE.isEmpty() && RETRY_AFTER_TICK.isEmpty()) {
            pruneTicks = 0;
            return;
        }
        if (++pruneTicks % PRUNE_INTERVAL_TICKS != 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            // 回标题界面 / 正在连接：没有任何 BE 还属于"当前世界"，整批作废。
            reset();
            return;
        }
        SoundManager soundManager = minecraft.getSoundManager();
        for (Map.Entry<BlockEntity, WaterIntakeVoidHum> entry : new ArrayList<>(ACTIVE.entrySet())) {
            BlockEntity be = entry.getKey();
            WaterIntakeVoidHum hum = entry.getValue();
            if (be == null || hum == null
                    || be.isRemoved() || be.getLevel() != level
                    || hum.isStopped() || hum.dimblend$expectedLevel() != level) {
                drop(be, hum, soundManager);
            }
        }
        for (BlockEntity be : new ArrayList<>(RETRY_AFTER_TICK.keySet())) {
            if (be == null || be.isRemoved() || be.getLevel() != level) {
                RETRY_AFTER_TICK.remove(be);
            }
        }
    }

    /**
     * 硬停并丢弃全部实例。
     *
     * <p>两个 stop 都要调：{@code dimblend$stop()} 只是把 {@code TickableSoundInstance} 的
     * {@code stopped} 标记置位（引擎下一次 {@code tickNonPaused} 才会看到），
     * {@code SoundManager#stop} 则立刻把底层 {@code Channel} 停掉。只做前者会白等一个
     * {@code tickNonPaused}，只做后者会留下一条 {@code isStopped() == false} 的僵尸实例让
     * {@link #maintainHum} 以为"还在跟踪"而永不重启。</p>
     */
    private static void stopAll(SoundManager soundManager) {
        for (Map.Entry<BlockEntity, WaterIntakeVoidHum> entry : new ArrayList<>(ACTIVE.entrySet())) {
            WaterIntakeVoidHum hum = entry.getValue();
            if (hum == null) {
                continue;
            }
            hum.dimblend$stop();
            if (soundManager != null) {
                soundManager.stop(hum);
            }
            if (entry.getKey() instanceof WaterIntakeVoidAccess access && access.dimblend$voidHum() == hum) {
                access.dimblend$setVoidHum(null);
            }
        }
        ACTIVE.clear();
        RETRY_AFTER_TICK.clear();
    }

    /**
     * 起点与方向都过投影：地面机器退化成原坐标，Sable 车体上则是世界空间的真实朝向。
     */
    private static void spawnParticles(ClientLevel level, BlockPos pos, Direction outFace, boolean spraying) {
        Vec3 center = anchorOf(level, pos);
        RandomSource random = level.random;
        Vec3 upAxis = worldDirection(level, pos, Direction.UP);
        WaterIntakeVoidRules.PortalPoint centerPoint = toPortalPoint(center);
        WaterIntakeVoidRules.PortalPoint upPoint = toPortalPoint(upAxis);
        Vec3 localCenter = Vec3.atCenterOf(pos);
        boolean onSubLevel = center.distanceToSqr(localCenter) > 1.0E-6D;
        WaterIntakeVoidRules.PortalPoint xAxis = onSubLevel
                ? toPortalPoint(worldDirection(level, pos, Direction.EAST)) : null;
        WaterIntakeVoidRules.PortalPoint yAxis = onSubLevel ? upPoint : null;
        WaterIntakeVoidRules.PortalPoint zAxis = onSubLevel
                ? toPortalPoint(worldDirection(level, pos, Direction.SOUTH)) : null;
        WaterIntakeVoidRules.PortalPoint localUp = new WaterIntakeVoidRules.PortalPoint(0.0D, 1.0D, 0.0D);
        Minecraft minecraft = onSubLevel ? Minecraft.getInstance() : null;
        BlockPos immutablePos = onSubLevel ? pos.immutable() : null;
        BlockState currentState = onSubLevel ? level.getBlockState(pos) : null;
        for (Direction side : PORTAL_SIDES) {
            double targetInset = lerp(WaterIntakeVoidRules.PORTAL_TARGET_INSET_MIN,
                    WaterIntakeVoidRules.PORTAL_TARGET_INSET_MAX, random.nextDouble());
            double lateralEnd = signed(random.nextDouble(), WaterIntakeVoidRules.PORTAL_LATERAL_END_JITTER);
            double verticalEnd = signed(random.nextDouble(), WaterIntakeVoidRules.PORTAL_VERTICAL_END_JITTER);
            double outwardDistance = lerp(WaterIntakeVoidRules.PORTAL_OUTWARD_DISTANCE_MIN,
                    WaterIntakeVoidRules.PORTAL_OUTWARD_DISTANCE_MAX, random.nextDouble());
            double lateralStart = signed(random.nextDouble(), WaterIntakeVoidRules.PORTAL_LATERAL_START_JITTER);
            double verticalStart = signed(random.nextDouble(), WaterIntakeVoidRules.PORTAL_VERTICAL_START_JITTER);
            if (!onSubLevel) {
                // 地面机器：投影是恒等，维持零开销的 level.addParticle 路径。
                Vec3 sideAxis = worldDirection(level, pos, side);
                Vec3 tangentAxis = worldDirection(level, pos, side.getClockWise());
                WaterIntakeVoidRules.PortalParticleSample sample = WaterIntakeVoidRules.computeInwardPortalParticle(
                        centerPoint,
                        toPortalPoint(sideAxis),
                        toPortalPoint(tangentAxis),
                        upPoint,
                        targetInset, lateralEnd, verticalEnd,
                        outwardDistance, lateralStart, verticalStart);
                level.addParticle(ParticleTypes.REVERSE_PORTAL,
                        sample.xStart(), sample.yStart(), sample.zStart(),
                        sample.xd(), sample.yd(), sample.zd());
                continue;
            }
            Direction tangent = side.getClockWise();
            WaterIntakeVoidRules.PortalLocalTrajectory trajectory = WaterIntakeVoidRules.computeLocalPortalTrajectory(
                    new WaterIntakeVoidRules.PortalPoint(side.getStepX(), side.getStepY(), side.getStepZ()),
                    new WaterIntakeVoidRules.PortalPoint(tangent.getStepX(), tangent.getStepY(), tangent.getStepZ()),
                    localUp,
                    targetInset, lateralEnd, verticalEnd,
                    outwardDistance, lateralStart, verticalStart);
            WaterIntakeVoidRules.PortalPoint worldStart = WaterIntakeVoidRules.projectLocalOffset(
                    centerPoint, xAxis, yAxis, zAxis, trajectory.startLocal());
            // 速度给 0：后续位置完全由我们每 tick 按最新 Sable 位姿重投影，粒子自身不会在旧世界位置漂移。
            Particle particle = minecraft.particleEngine.createParticle(ParticleTypes.REVERSE_PORTAL,
                    worldStart.x(), worldStart.y(), worldStart.z(), 0.0D, 0.0D, 0.0D);
            if (particle != null) {
                if (TRACKED_PORTAL_PARTICLES.size() >= MAX_TRACKED_PORTAL_PARTICLES) {
                    TrackedPortalParticle evicted = TRACKED_PORTAL_PARTICLES.remove(0);
                    Particle evictedParticle = evicted.particle.get();
                    if (evictedParticle != null) {
                        // 被挤出跟踪表的粒子不会再被重投影，必须一并从粒子引擎移除，不能留成冻在半空的残骸。
                        evictedParticle.remove();
                    }
                }
                TRACKED_PORTAL_PARTICLES.add(new TrackedPortalParticle(particle, level, immutablePos, currentState,
                        trajectory, particle.getLifetime()));
            }
        }
        if (!spraying || outFace == null) {
            return;
        }
        Vec3 worldDir = worldDirection(level, pos, outFace);
        Vec3 base = center.add(worldDir.scale(SPRAY_OFFSET));
        for (int i = 0; i < SPLASH_PARTICLES; i++) {
            double dx = (random.nextDouble() - 0.5D) * 0.30D;
            double dy = (random.nextDouble() - 0.5D) * 0.30D;
            double dz = (random.nextDouble() - 0.5D) * 0.30D;
            level.addParticle(ParticleTypes.SPLASH,
                    base.x + dx, base.y + dy, base.z + dz,
                    worldDir.x * 0.30D + dx * 0.25D,
                    -0.12D + worldDir.y * 0.30D + dy * 0.25D,
                    worldDir.z * 0.30D + dz * 0.25D);
        }
    }

    /**
     * 每客户端 tick 把跟随 Sable 子层级的 ReversePortal 粒子重新投影到该方块当前世界位姿。
     * 由 {@link #pruneInactive()} 在节流之前无条件调用（列表空时只是一次 isEmpty）。
     */
    private static void tickTrackedPortalParticles() {
        if (TRACKED_PORTAL_PARTICLES.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel currentLevel = minecraft.level;
        if (currentLevel == null) {
            clearTrackedPortalParticles();
            return;
        }
        // 与 vanilla Minecraft#tick() 对 particleEngine.tick() 的门控完全一致：
        // 暂停或 tick 冻结时粒子 age 不前进，我们的 step 也不能前进，否则轨迹和寿命脱拍。
        if (minecraft.isPaused() || !currentLevel.tickRateManager().runsNormally()) {
            return;
        }
        Iterator<TrackedPortalParticle> iterator = TRACKED_PORTAL_PARTICLES.iterator();
        while (iterator.hasNext()) {
            TrackedPortalParticle tracked = iterator.next();
            Particle particle = tracked.particle.get();
            if (particle == null || !particle.isAlive() || tracked.level != currentLevel
                    || tracked.step >= tracked.lifetime) {
                if (particle != null && particle.isAlive()) {
                    particle.remove();
                }
                iterator.remove();
                continue;
            }
            if (!currentLevel.isLoaded(tracked.pos)
                    || !currentLevel.getBlockState(tracked.pos).equals(tracked.blockState)) {
                particle.remove();
                iterator.remove();
                continue;
            }
            tracked.step++;
            Vec3 center = anchorOf(currentLevel, tracked.pos);
            Vec3 xAxis = worldDirection(currentLevel, tracked.pos, Direction.EAST);
            Vec3 yAxis = worldDirection(currentLevel, tracked.pos, Direction.UP);
            Vec3 zAxis = worldDirection(currentLevel, tracked.pos, Direction.SOUTH);
            WaterIntakeVoidRules.PortalPoint local = WaterIntakeVoidRules.evaluateLocalPortalOffset(
                    tracked.trajectory.startLocal(), tracked.trajectory.endLocal(), tracked.step, tracked.lifetime);
            WaterIntakeVoidRules.PortalPoint world = WaterIntakeVoidRules.projectLocalOffset(
                    toPortalPoint(center), toPortalPoint(xAxis), toPortalPoint(yAxis), toPortalPoint(zAxis), local);
            particle.setPos(world.x(), world.y(), world.z());
        }
    }

    private static WaterIntakeVoidRules.PortalPoint toPortalPoint(Vec3 v) {
        return new WaterIntakeVoidRules.PortalPoint(v.x, v.y, v.z);
    }

    private static double lerp(double min, double max, double t) {
        return min + (max - min) * t;
    }

    private static double signed(double t, double amplitude) {
        return (t * 2.0D - 1.0D) * amplitude;
    }

    /**
     * 世界空间里的输出方向（R2 P2-3）。
     *
     * <p>两个取样点都取在本机<b>自己的那一格体素内部</b>：格中心，以及从中心沿出口面推
     * {@link #DIRECTION_TIP_OFFSET} 格的那个点。分别投影后相减，子层级的平移/旋转/缩放就都包含在
     * {@code delta} 里，不需要读 pose 也不需要知道车体朝向。</p>
     *
     * <p><b>为什么不能拿 {@code pos.relative(outFace)} 当第二点。</b>那是邻格中心，已经跨出本机
     * 所在的那一格，也就可能跨出 Sable plot 的边界：投影要么落到另一块子层级上（方向乱指），
     * 要么因为"这个点不在任何 plot 里"而退回原坐标（方向坍缩）。0.1 格仍在同一体素内，
     * 两点必然同属一个 plot，于是任意 3D 旋转下都精确。</p>
     *
     * <p>两点投影后重合（极端缩放的退化情况）时退回原朝向量，粒子至少还朝出口面飞。</p>
     */
    private static Vec3 worldDirection(ClientLevel level, BlockPos pos, Direction outFace) {
        Vec3 localCenter = Vec3.atCenterOf(pos);
        Vec3 localTip = localCenter.add(
                outFace.getStepX() * DIRECTION_TIP_OFFSET,
                outFace.getStepY() * DIRECTION_TIP_OFFSET,
                outFace.getStepZ() * DIRECTION_TIP_OFFSET);
        Vec3 delta = project(level, localTip).subtract(project(level, localCenter));
        return delta.lengthSqr() > 1.0E-8D ? delta.normalize() : Vec3.atLowerCornerOf(outFace.getNormal());
    }

    private static Vec3 anchorOf(ClientLevel level, BlockPos pos) {
        return project(level, Vec3.atCenterOf(pos));
    }

    /** 一个 plot 空间坐标 → 世界坐标；{@code dimblend} 缺席或投影失败时退回原坐标。 */
    private static Vec3 project(ClientLevel level, Vec3 local) {
        if (!ModList.get().isLoaded("dimblend")) {
            return local;
        }
        Vec3 projected = WorldPositions.projectToWorld(level, local);
        return projected != null ? projected : local;
    }

    private WaterIntakeVoidClient() {
    }
}
