package dimblend.experience.compat.tacz;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.sable.SableWorldPosition;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.LogicalSide;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * TaCZ 枪声引怪的服务端处理器（批次 1219）。
 *
 * <p>背景：TaCZ 每发都在服务端 post {@code GunFireEvent(LogicalSide.SERVER)}，但它的第三人称枪声
 * 只给半径内玩家发网络包（{@code SoundManager.sendSoundToNearby}），既不走 {@code Level#playSound}
 * 也不发任何 {@code GameEvent}——原版怪对枪声完全无感。本类在服务端听同一个事件，按 TaCZ 自己的
 * {@code soundDistance}（{@code AttachmentCacheProperty#getCache(SilenceModifier.ID)}，默认 64、
 * 消音器约 16）当「怪物听觉半径」主动驱动怪物 AI，并顺带把枪声转成限频的
 * {@code GameEvent.EXPLODE} 振动让监守者/幽匿传感器也能听到。</p>
 *
 * <p>TPS 护栏（常量与判定全在纯函数类 {@link TaczGunshotAttractRules} 里，单测直接覆盖）：</p>
 * <ul>
 *   <li>同一射击者两次扫描至少间隔 {@code SHOOTER_COOLDOWN_TICKS = 10}（全自动武器也只 2 次/秒）；</li>
 *   <li>全服每 tick 至多 {@code MAX_SCANS_PER_TICK = 4} 次 AABB 查询，超出的射击者本 tick 直接跳过；</li>
 *   <li>半径夹到 [8, 96]；单次扫描只处理最近的 {@code MAX_MOBS_PER_SCAN = 16} 只怪；</li>
 *   <li>{@code GameEvent.EXPLODE} 每射击者每 {@code GAME_EVENT_COOLDOWN_TICKS = 20} tick 至多一次；</li>
 *   <li>事件回调的 O(1) 快路径（判侧/判存活/查 map/判冷却）在冷却命中的绝大多数开火上零分配；
 *       没有任何 per-tick 全服遍历，{@code ServerStoppingEvent} 清空状态表，表过大时顺手清过期项。</li>
 * </ul>
 *
 * <p>两级行为（{@link TaczGunshotAttractRules#decideAction}）：内圈
 * {@code min(radius × 0.40, 24)} 且有视线 → {@code setTarget(shooter)}；外圈 → 无目标的怪
 * {@code navigation.moveTo(声源, INVESTIGATE_SPEED)} 去调查。已经在追射击者的怪跳过；已经锁定
 * 更近玩家的怪不抢；猪灵/疣猪兽/僵尸疣猪兽/旋风人这类 brain 驱动怪只调查不 {@code setTarget}
 * （它们的 {@code getTarget()} 读 brain 记忆，{@code Mob#setTarget} 写不进去）。</p>
 *
 * <p>Sable 坐标系（绝不混用）：</p>
 * <ul>
 *   <li>扫描 1 —— 以 {@code SableWorldPosition.project(level, shooter.position())} 投影出的 world
 *       逻辑位置为圆心，处理 world 系怪（不在任何子层级内），距离/导航全用 world 坐标；</li>
 *   <li>扫描 2 —— 仅当射击者在某个子层级里：以 {@code shooter.position()}（plot 坐标）为圆心，
 *       只处理与射击者<b>同一个</b>子层级的怪，距离/导航全用 plot 坐标；</li>
 *   <li>射击者在子层级、怪在 world（跨系）时不做 LOS/aggro，只让闲着的 world 怪去 world 声源处
 *       调查（{@code setTarget} 后怪寻路目标是 plot 坐标，追不上）。</li>
 * </ul>
 *
 * <p><b>没有任何 TaCZ 编译期依赖</b>：{@code GunFireEvent}、{@code IGunOperator}、
 * {@code SilenceModifier} 与 fastutil {@code Pair} 全部 {@code Class.forName} + {@code Method}
 * 反射；只在这一步失败时整体退化为「不引怪」。TaCZ 缺席时根本不会调用 {@link #register()}
 * （由 {@code DimBlend} 的 {@code isLoaded("tacz")} 门控）。</p>
 */
public final class TaczGunshotMobAttract {

    private static final String GUN_FIRE_EVENT_CLASS = "com.tacz.guns.api.event.common.GunFireEvent";
    private static final String GUN_OPERATOR_CLASS = "com.tacz.guns.api.entity.IGunOperator";
    private static final String ATTACHMENT_CACHE_PROPERTY_CLASS =
            "com.tacz.guns.resource.modifier.AttachmentCacheProperty";
    private static final String SILENCE_MODIFIER_CLASS = "com.tacz.guns.resource.modifier.custom.SilenceModifier";
    private static final String FASTUTIL_PAIR_CLASS = "it.unimi.dsi.fastutil.Pair";
    /** {@code GunProperties.SILENCE.name()}：{@code SilenceModifier.ID} 的编译期字面量回落。 */
    private static final String SILENCE_ID_FALLBACK = "SILENCE";

    /** 射击者状态表超过这个条目数时顺手清一遍过期项（防长期运行内存泄漏）。 */
    private static final int PRUNE_THRESHOLD = 128;
    /** 超过这么多 tick 没再开火的射击者记录视为过期。 */
    private static final long STALE_TICKS = 1200L;

    private static boolean registered;
    private static boolean warned;

    /** 每个射击者的节流状态（只在服务器主线程读写）。 */
    private static final class ShooterState {
        long lastScanTick;
        boolean hasScanned;
        long lastGameEventTick;
        boolean hasFiredGameEvent;
    }

    /** TaCZ 枪声参数：{@code soundDistance}（<= 0 表示取不到，走回落）与是否消音（{@code useSilenceSound}）。 */
    private record SoundProfile(int soundDistance, boolean silenced) {
        static final SoundProfile UNAVAILABLE = new SoundProfile(0, false);
    }

    private static final Map<UUID, ShooterState> SHOOTER_STATES = new HashMap<>();
    /** 全服每 tick 的扫描预算：{@code scanTickStamp} 换 tick 时清零 {@code scansThisTick}。 */
    private static long scanTickStamp = Long.MIN_VALUE;
    private static int scansThisTick;

    // ---- TaCZ 反射句柄（首次使用时解析一次） ----
    private static volatile boolean refsResolved;
    private static Method fromLivingEntityMethod;
    private static Method getCachePropertyMethod;
    private static Method getCacheMethod;
    private static Field silenceIdField;
    private static Method pairLeftMethod;
    private static Method pairRightMethod;

    /**
     * Called from {@code DimBlend} only when TaCZ is loaded. Never throws：订阅失败时整体退化为无行为。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static synchronized void register() {
        if (registered) {
            return;
        }
        try {
            Class<?> eventType = Class.forName(GUN_FIRE_EVENT_CLASS);
            Method getLogicalSide = eventType.getMethod("getLogicalSide");
            Method getShooter = eventType.getMethod("getShooter");
            Consumer<Object> listener = event -> handle(event, getLogicalSide, getShooter);
            // No compile-time TaCZ type exists here: the raw (Class, Consumer) overload lets the bus
            // dispatch by the reflected event class while our consumer receives a plain Object.
            NeoForge.EVENT_BUS.addListener((Class) eventType, (Consumer) listener);
            NeoForge.EVENT_BUS.addListener((Consumer<ServerStoppingEvent>) event -> clearState());
            registered = true;
        } catch (Throwable t) {
            DimBlend.LOGGER.warn("[dimblend_experience] TaCZ gunshot mob attraction disabled: "
                    + "TaCZ gun fire event unavailable ({})", t.toString());
        }
    }

    /** Exposed for tests/audit only: whether the reflective subscription succeeded. */
    public static synchronized boolean isRegistered() {
        return registered;
    }

    /** 清空所有节流/预算状态（{@code ServerStoppingEvent} 钩子；测试可重置）。 */
    static void clearState() {
        SHOOTER_STATES.clear();
        scanTickStamp = Long.MIN_VALUE;
        scansThisTick = 0;
    }

    private static void handle(Object event, Method getLogicalSide, Method getShooter) {
        try {
            if (!(getLogicalSide.invoke(event) instanceof LogicalSide side) || side != LogicalSide.SERVER) {
                return;
            }
            if (!(getShooter.invoke(event) instanceof LivingEntity shooter)) {
                return;
            }
            if (!(shooter.level() instanceof ServerLevel level)) {
                return;
            }
            if (!shooter.isAlive()) {
                return;
            }
            if (shooter instanceof Player player && (player.isCreative() || player.isSpectator())) {
                return;
            }
            long now = level.getGameTime();
            ShooterState state = SHOOTER_STATES.get(shooter.getUUID());
            if (state == null) {
                state = new ShooterState();
                SHOOTER_STATES.put(shooter.getUUID(), state);
                if (SHOOTER_STATES.size() > PRUNE_THRESHOLD) {
                    pruneStaleStates(now);
                }
            }
            if (!TaczGunshotAttractRules.isScanReady(now, state.lastScanTick, state.hasScanned)) {
                return;
            }
            if (!tryStartScan(now)) {
                return;
            }
            state.lastScanTick = now;
            state.hasScanned = true;

            SoundProfile sound = readSoundProfile(shooter);
            double radius = TaczGunshotAttractRules.resolveRadius(sound.soundDistance(), sound.silenced());

            boolean sable = ModList.get() != null && ModList.get().isLoaded("sable");
            Vec3 soundWorld = worldSoundOrigin(level, shooter);

            // Rate-limited vibration: lets Wardens / Sculk Sensors "hear" the gunshot as an explosion.
            if (TaczGunshotAttractRules.isGameEventReady(now, state.lastGameEventTick, state.hasFiredGameEvent)) {
                state.lastGameEventTick = now;
                state.hasFiredGameEvent = true;
                level.gameEvent(shooter, GameEvent.EXPLODE, BlockPos.containing(soundWorld));
            }

            boolean shooterInSubLevel = sable && TaczGunshotSableBridge.isInSubLevel(shooter);

            // Scan 1 — world-space mobs around the world-projected sound origin (world coordinates).
            scanMobs(level, shooter, soundWorld, radius, sable,
                    mob -> !sable || !TaczGunshotSableBridge.isInSubLevel(mob),
                    !shooterInSubLevel,
                    soundWorld);

            // Scan 2 — mobs inside the same Sable sub-level as the shooter (plot coordinates only).
            if (shooterInSubLevel) {
                scanMobs(level, shooter, shooter.position(), radius, sable,
                        mob -> TaczGunshotSableBridge.isInSameSubLevel(shooter, mob),
                        true,
                        shooter.position());
            }
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                DimBlend.LOGGER.warn("[dimblend_experience] TaCZ gunshot mob attraction handler failed ({})",
                        t.toString());
            }
        }
    }

    /** 全服每 tick 的扫描预算门控：本 tick 已用满 {@code MAX_SCANS_PER_TICK} 次就拒绝本次扫描。 */
    private static boolean tryStartScan(long nowTick) {
        if (nowTick != scanTickStamp) {
            scanTickStamp = nowTick;
            scansThisTick = 0;
        }
        if (!TaczGunshotAttractRules.hasScanBudget(scansThisTick)) {
            return false;
        }
        scansThisTick++;
        return true;
    }

    private static void pruneStaleStates(long nowTick) {
        Iterator<Map.Entry<UUID, ShooterState>> iterator = SHOOTER_STATES.entrySet().iterator();
        while (iterator.hasNext()) {
            ShooterState state = iterator.next().getValue();
            if (!state.hasScanned || nowTick - state.lastScanTick > STALE_TICKS) {
                iterator.remove();
            }
        }
    }

    /** 枪声在 world 逻辑坐标里的位置：射击者在 Sable 子层级里则按 logicalPose 投影，否则原样。 */
    private static Vec3 worldSoundOrigin(ServerLevel level, LivingEntity shooter) {
        return SableWorldPosition.project(level, shooter.position());
    }

    /**
     * 以 {@code center} 为圆心扫一次怪。
     *
     * @param spaceFilter          只保留与本次扫描同坐标系的怪（world 系或同一子层级）
     * @param shooterInSameSpace   射击者是否与这批怪在同一坐标系（跨系时只能调查，不能 LOS/aggro）
     * @param navTarget            怪要去「调查」的目标点（与怪自身同一坐标系）
     */
    private static void scanMobs(ServerLevel level, LivingEntity shooter, Vec3 center, double radius,
            boolean sable, Predicate<PathfinderMob> spaceFilter, boolean shooterInSameSpace, Vec3 navTarget) {
        double radiusSq = radius * radius;
        AABB box = AABB.ofSize(center, radius * 2.0D, radius * 2.0D, radius * 2.0D);
        List<PathfinderMob> candidates = level.getEntitiesOfClass(PathfinderMob.class, box,
                mob -> isAttractable(mob, shooter)
                        && spaceFilter.test(mob)
                        && mob.position().distanceToSqr(center) <= radiusSq);
        if (candidates.isEmpty()) {
            return;
        }
        candidates.sort(Comparator.comparingDouble(mob -> mob.position().distanceToSqr(center)));
        int count = TaczGunshotAttractRules.capMobCount(candidates.size());
        for (int i = 0; i < count; i++) {
            processMob(candidates.get(i), shooter, center, radius, shooterInSameSpace, navTarget);
        }
    }

    private static void processMob(PathfinderMob mob, LivingEntity shooter, Vec3 center, double radius,
            boolean shooterInSameSpace, Vec3 navTarget) {
        double distance = Math.sqrt(mob.position().distanceToSqr(center));
        boolean canAggro = shooterInSameSpace && supportsDirectTarget(mob);
        double innerRadius = TaczGunshotAttractRules.innerAggroRadius(radius);
        boolean lineOfSight = canAggro && distance <= innerRadius && mob.hasLineOfSight(shooter);

        LivingEntity target = mob.getTarget();
        boolean hasLivingTarget = target != null && target.isAlive();
        boolean targetIsShooter = target == shooter;
        boolean targetIsPlayer = target instanceof Player;
        double targetDistance = hasLivingTarget ? Math.sqrt(target.distanceToSqr(mob)) : Double.MAX_VALUE;

        TaczGunshotAttractRules.Action action = TaczGunshotAttractRules.decideAction(
                distance, radius, canAggro, lineOfSight,
                hasLivingTarget, targetIsShooter, targetIsPlayer, targetDistance);
        switch (action) {
            case AGGRO -> mob.setTarget(shooter);
            case INVESTIGATE -> {
                mob.getNavigation().moveTo(navTarget.x, navTarget.y, navTarget.z,
                        TaczGunshotAttractRules.INVESTIGATE_SPEED);
                mob.getLookControl().setLookAt(navTarget.x, navTarget.y, navTarget.z);
            }
            case SKIP -> {
            }
        }
    }

    /** 候选怪预筛：敌对、活着、有 AI、非幼年、非 Boss、不是射击者自己。 */
    private static boolean isAttractable(PathfinderMob mob, LivingEntity shooter) {
        return mob != shooter
                && mob instanceof Enemy
                && mob.isAlive()
                && !mob.isRemoved()
                && !mob.isNoAi()
                && !mob.isBaby()
                && !isBoss(mob);
    }

    private static boolean isBoss(PathfinderMob mob) {
        // 末影龙不是 PathfinderMob（extends Mob），进不了候选集；这里只需挡 wither / warden 及
        // neoforge:bosses 标签里的其它 Boss。
        return mob.getType().is(Tags.EntityTypes.BOSSES)
                || mob instanceof WitherBoss
                || mob instanceof Warden;
    }

    /**
     * 该怪的 {@code setTarget(LivingEntity)} 是否真的有效：{@code AbstractPiglin}（猪灵/猪灵蛮兵）、
     * {@code Hoglin}、{@code Zoglin}、{@code Breeze} 的 {@code getTarget()} 读 brain 的
     * {@code ATTACK_TARGET} 记忆而不是 {@code Mob.target} 字段，写字段无效 → 这些怪只走「调查」。
     */
    private static boolean supportsDirectTarget(PathfinderMob mob) {
        return !(mob instanceof AbstractPiglin)
                && !(mob instanceof Hoglin)
                && !(mob instanceof Zoglin)
                && !(mob instanceof Breeze);
    }

    // ---- TaCZ 枪声半径反射 ----

    /**
     * 读 TaCZ 的 {@code soundDistance}：{@code IGunOperator.fromLivingEntity(shooter).getCacheProperty()
     * .getCache(SilenceModifier.ID)} 返回 {@code Pair<Integer, Boolean>}（left = 第三人称枪声距离，
     * 已含消音器等附件 modifier；right = 是否改用消音音效）。任何一步失败都返回
     * {@link SoundProfile#UNAVAILABLE}，由 {@link TaczGunshotAttractRules#resolveRadius} 回落默认值。
     */
    private static SoundProfile readSoundProfile(LivingEntity shooter) {
        resolveRefs();
        if (fromLivingEntityMethod == null) {
            return SoundProfile.UNAVAILABLE;
        }
        try {
            Object operator = fromLivingEntityMethod.invoke(null, shooter);
            if (operator == null) {
                return SoundProfile.UNAVAILABLE;
            }
            Object cacheProperty = getCachePropertyMethod.invoke(operator);
            if (cacheProperty == null) {
                return SoundProfile.UNAVAILABLE;
            }
            String silenceId = silenceIdField != null ? (String) silenceIdField.get(null) : SILENCE_ID_FALLBACK;
            if (silenceId == null) {
                silenceId = SILENCE_ID_FALLBACK;
            }
            Object pair = getCacheMethod.invoke(cacheProperty, silenceId);
            if (pair == null) {
                return SoundProfile.UNAVAILABLE;
            }
            int soundDistance = ((Number) pairLeftMethod.invoke(pair)).intValue();
            boolean silenced = Boolean.TRUE.equals(pairRightMethod.invoke(pair));
            return new SoundProfile(soundDistance, silenced);
        } catch (Throwable t) {
            return SoundProfile.UNAVAILABLE;
        }
    }

    private static synchronized void resolveRefs() {
        if (refsResolved) {
            return;
        }
        refsResolved = true;
        try {
            Class<?> operatorClass = Class.forName(GUN_OPERATOR_CLASS);
            Class<?> cacheClass = Class.forName(ATTACHMENT_CACHE_PROPERTY_CLASS);
            Class<?> pairClass = Class.forName(FASTUTIL_PAIR_CLASS);
            fromLivingEntityMethod = operatorClass.getMethod("fromLivingEntity", LivingEntity.class);
            getCachePropertyMethod = operatorClass.getMethod("getCacheProperty");
            getCacheMethod = cacheClass.getMethod("getCache", String.class);
            pairLeftMethod = pairClass.getMethod("left");
            pairRightMethod = pairClass.getMethod("right");
            try {
                silenceIdField = Class.forName(SILENCE_MODIFIER_CLASS).getField("ID");
            } catch (Throwable ignored) {
                silenceIdField = null; // fall back to the compile-time literal "SILENCE"
            }
        } catch (Throwable t) {
            fromLivingEntityMethod = null;
            getCachePropertyMethod = null;
            getCacheMethod = null;
            silenceIdField = null;
            pairLeftMethod = null;
            pairRightMethod = null;
        }
    }

    private TaczGunshotMobAttract() {
    }
}