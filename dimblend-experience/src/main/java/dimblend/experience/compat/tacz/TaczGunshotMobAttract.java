package dimblend.experience.compat.tacz;

import dimblend.experience.DimBlend;
import dimblend.experience.compat.sable.SableWorldPosition;
import dimblend.experience.tuning.TuningSettings;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Dolphin;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.animal.PolarBear;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.LogicalSide;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * TaCZ 枪声生物反应的服务端处理器（批次 1220 重做，Q7 + Q8）。
 *
 * <p>背景：TaCZ 每发都在服务端 post {@code GunFireEvent(LogicalSide.SERVER)}，它的 3P 枪声
 * 只给半径内玩家发客户端包，既不走 {@code Level#playSound} 也不发任何 {@code GameEvent}——
 * 原版怪对枪声完全无感。本类在服务端听同一个事件，按「弹药响度等级」驱动三类生物：</p>
 * <ul>
 *   <li><b>响度</b>：{@code gunItemStack → IGun#getGunId → TimelessAPI#getCommonGunIndex →
 *       GunData#getAmmoId} 得到弹药 id，再用 {@link TaczAmmoLoudnessRegistry} 查配方算出的原始响度
 *       （{@link TaczAmmoLoudnessRules}）；原始响度 ≤ 0（无配方/火药 0）整发跳过。</li>
 *   <li><b>消音</b>：{@code IGunOperator.fromLivingEntity(shooter).getCacheProperty()
 *       .getCache(SilenceModifier.ID).right()}（{@code use_silence_sound}，true 才算装了消音器；
 *       缓存 ID 回落字面量为 {@code "silence"}）。消音 → 响度折半向上取整后再封顶 128 格
 *       （{@link TaczAmmoLoudnessRules#effectiveRadius}）。</li>
 *   <li><b>中立生物</b>（{@code NeutralMob}，优先级高于 {@code Enemy}：末影人/僵尸猪灵归中立）：
 *       常规枪声完全无视；仅当 {@code !silenced && postSilencer > 128} 时，在 128 格内把距离开枪
 *       玩家最近的 1 只未敌对、非幼年、非已驯服宠物、非玩家建造铁傀儡的中立生物变为敌对
 *       （{@code setTarget} + {@code setPersistentAngerTarget} + {@code startPersistentAngerTimer}）。</li>
 *   <li><b>敌对生物</b>（{@code Enemy} 且非 {@code NeutralMob}）：生效半径内吸引——内圈
 *       {@code min(半径 × 0.40, 24)} 且有视线 → {@code setTarget(shooter)}；外圈 → 无目标的怪
 *       {@code navigation.moveTo(声源, 1.15)} 去调查；Brain 怪（猪灵/疣猪兽/僵尸疣猪兽/旋风人）
 *       只调查；Boss 排除。</li>
 *   <li><b>被动生物</b>（{@code PathfinderMob} 非 {@code Enemy}、非 {@code NeutralMob}，且非已驯服
 *       宠物/村民/玩家建造铁傀儡）：生效半径内被驱散——{@code DefaultRandomPos.getPosAway(mob, 8, 4,
 *       声源)}，失败则沿远离声源方向兜底 8 格，{@code navigation.moveTo(落点, 1.35)} 逃跑。</li>
 * </ul>
 *
 * <p>TPS 护栏（常量与判定全在纯函数类 {@link TaczGunshotAttractRules} /
 * {@link TaczAmmoLoudnessRules} 里，单测直接覆盖）：同一射击者两次扫描至少间隔 10 tick；全服每 tick
 * 至多 4 次扫描预算；每次扫描就一次 AABB 查询（world 系 + 同子层级各一次），敌对/被动各取最近 16 只；
 * 半径封顶 128 格；{@code GameEvent.EXPLODE} 每射击者每 20 tick 至多一次；{@code ServerStoppingEvent}
 * 清空状态表；表过大时顺手清过期项。</p>
 *
 * <p>Sable 坐标系（绝不混用）：</p>
 * <ul>
 *   <li>扫描 1 —— 以 {@code SableWorldPosition.project(level, shooter.position())} 投影出的 world
 *       逻辑位置为圆心，处理 world 系怪（不在任何子层级内），距离/导航全用 world 坐标；</li>
 *   <li>扫描 2 —— 仅当射击者在某个子层级里：以 {@code shooter.position()}（plot 坐标）为圆心，
 *       只处理与射击者<b>同一个</b>子层级的怪，距离/导航全用 plot 坐标；</li>
 *   <li>射击者在子层级、怪在 world（跨系）时敌对怪只调查不 {@code setTarget}，被动怪仍可朝
 *       world 投影声源的反方向逃散；中立激怒在两次扫描收集到的候选里按坐标空间内距离取最近。</li>
 * </ul>
 *
 * <p><b>没有任何 TaCZ 编译期依赖</b>：{@code GunFireEvent}、{@code IGun}、{@code IGunOperator}、
 * {@code TimelessAPI}、{@code SilenceModifier} 与 fastutil {@code Pair} 全部 {@code Class.forName}
 * + {@code Method} 反射；反射失败时整体退化为「无行为」。TaCZ 缺席时根本不会调用 {@link #register()}
 * （由 {@code DimBlend} 的 {@code isLoaded("tacz")} 门控）。</p>
 */
public final class TaczGunshotMobAttract {

    private static final String GUN_FIRE_EVENT_CLASS = "com.tacz.guns.api.event.common.GunFireEvent";
    private static final String GUN_CLASS = "com.tacz.guns.api.item.IGun";
    private static final String TIMELESS_API_CLASS = "com.tacz.guns.api.TimelessAPI";
    private static final String GUN_INDEX_CLASS = "com.tacz.guns.resource.index.CommonGunIndex";
    private static final String GUN_DATA_CLASS = "com.tacz.guns.resource.pojo.data.gun.GunData";
    private static final String GUN_OPERATOR_CLASS = "com.tacz.guns.api.entity.IGunOperator";
    private static final String ATTACHMENT_CACHE_PROPERTY_CLASS =
            "com.tacz.guns.resource.modifier.AttachmentCacheProperty";
    private static final String SILENCE_MODIFIER_CLASS = "com.tacz.guns.resource.modifier.custom.SilenceModifier";
    private static final String FASTUTIL_PAIR_CLASS = "it.unimi.dsi.fastutil.Pair";
    /** {@code SilenceModifier.ID} 的真实值 = {@code GunProperties.SILENCE.name()} = {@code "silence"}。 */
    private static final String SILENCE_ID_FALLBACK = "silence";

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
        long lastActivityTick;
    }

    /** 本次枪声里「最近 1 只够格中立生物」的收集器（跨两次坐标系扫描共用）。 */
    private static final class NeutralTracker {
        final LivingEntity shooter;
        @Nullable
        PathfinderMob nearest;
        double nearestDistanceSq = Double.MAX_VALUE;

        NeutralTracker(LivingEntity shooter) {
            this.shooter = shooter;
        }

        void offer(PathfinderMob mob, double distanceSq) {
            if (distanceSq < nearestDistanceSq) {
                nearest = mob;
                nearestDistanceSq = distanceSq;
            }
        }

        void angerNearest() {
            PathfinderMob mob = nearest;
            if (mob == null || !mob.isAlive()) {
                return;
            }
            angerNeutral(mob, shooter);
        }
    }

    private static void angerNeutral(Mob mob, LivingEntity shooter) {
        mob.setTarget(shooter);
        if (mob instanceof NeutralMob neutral) {
            neutral.setPersistentAngerTarget(shooter.getUUID());
            neutral.startPersistentAngerTimer();
        }
    }

    private static final Map<UUID, ShooterState> SHOOTER_STATES = new HashMap<>();
    /** 全服每 tick 的扫描预算：{@code scanTickStamp} 换 tick 时清零 {@code scansThisTick}。 */
    private static long scanTickStamp = Long.MIN_VALUE;
    private static int scansThisTick;

    // ---- TaCZ 反射句柄（首次使用时解析一次；任一失败则全部置 null） ----
    private static volatile boolean refsResolved;
    private static Method fromLivingEntityMethod;
    private static Method getCachePropertyMethod;
    private static Method getCacheMethod;
    private static Field silenceIdField;
    private static Method pairRightMethod;
    private static Method getIGunOrNullMethod;
    private static Method getGunIdMethod;
    private static Method getCommonGunIndexMethod;
    private static Method getGunDataMethod;
    private static Method gunDataGetAmmoIdMethod;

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
            Method getGunItemStack = eventType.getMethod("getGunItemStack");
            Consumer<Object> listener = event -> handle(event, getLogicalSide, getShooter, getGunItemStack);
            // No compile-time TaCZ type exists here: subscribe at LOWEST with receiveCancelled=false
            // so shots cancelled by other listeners never prematurely anger or attract mobs.
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, (Class) eventType, (Consumer) listener);
            NeoForge.EVENT_BUS.addListener((Consumer<ServerStoppingEvent>) event -> clearState());
            registered = true;
        } catch (Throwable t) {
            DimBlend.LOGGER.warn("[dimblend_experience] TaCZ gunshot mob reaction disabled: "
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
        TaczAmmoLoudnessRegistry.invalidate();
    }

    private static void handle(Object event, Method getLogicalSide, Method getShooter, Method getGunItemStack) {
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
            if (!(getGunItemStack.invoke(event) instanceof ItemStack gunStack) || gunStack.isEmpty()) {
                return;
            }
            if (!isTaczGun(gunStack)) {
                return;
            }
            boolean sable = ModList.get() != null && ModList.get().isLoaded("sable");
            Vec3 soundWorld = worldSoundOrigin(level, shooter);
            boolean shooterInSubLevel = sable && TaczGunshotSableBridge.isInSubLevel(shooter);

            // 任意 TaCZ 枪械每次激发（不论口径、消音或弹药响度，且不受 10 tick 全半径扫描冷却节流），
            // 立即让物理半径 2 格内所有够格中立生物（僵尸猪灵含幼体、末影人、狼、蜜蜂、北极熊、铁傀儡、
            // 熊猫、羊驼、海豚、蜘蛛、成年猪灵及三方 NeutralMob）对开枪者敌对。
            angerCloseRangeNeutrals(level, shooter, sable, soundWorld);

            ResourceLocation ammoId = readAmmoId(gunStack);
            if (ammoId == null) {
                return;
            }
            int rawLoudness = TaczAmmoLoudnessRegistry.rawLoudnessFor(level.getRecipeManager(), ammoId);
            if (rawLoudness <= 0) {
                // 无配方或火药为 0 的弹药（如 create_armorer:melee_weapon）：跳过常规大半径吸引/驱散与幽匿震动。
                return;
            }

            long now = level.getGameTime();
            ShooterState state = SHOOTER_STATES.get(shooter.getUUID());
            if (state == null) {
                state = new ShooterState();
                state.lastActivityTick = now;
                SHOOTER_STATES.put(shooter.getUUID(), state);
                if (SHOOTER_STATES.size() > PRUNE_THRESHOLD) {
                    pruneStaleStates(now);
                }
            }

            // Q5：幽匿/监守者 GameEvent.EXPLODE 震动按 20 tick 冷却照常触发，不受结构隔离与 0% 响度倍率屏蔽。
            if (TaczGunshotAttractRules.isGameEventReady(now, state.lastGameEventTick, state.hasFiredGameEvent)) {
                state.lastGameEventTick = now;
                state.hasFiredGameEvent = true;
                state.lastActivityTick = now;
                level.gameEvent(shooter, GameEvent.EXPLODE, BlockPos.containing(soundWorld));
            }

            int loudnessPercent = TuningSettings.gunshotLoudnessPercent();
            if (TaczAmmoLoudnessRules.scaledRawLoudness(rawLoudness, loudnessPercent) <= 0) {
                // 全局响度倍率为 0%：关闭大半径聚怪与远距点名（贴脸 2 格激怒与幽匿震动已在上方执行）。
                return;
            }
            if (!TaczGunshotAttractRules.isScanReady(now, state.lastScanTick, state.hasScanned)) {
                return;
            }

            // Q2 + Q3：单次扫描内非阻塞计算射击者的室内/开阔地状态与所属精确结构构件集合。
            TaczGunshotStructureLocator.ScanContext structureContext = new TaczGunshotStructureLocator.ScanContext(
                    level, shooter, soundWorld, sable, TaczGunshotAttractRules.DEFAULT_STRUCTURE_INDOOR_POLICY);
            if (structureContext.shouldSkipLargeAreaScan()) {
                state.lastScanTick = now;
                state.hasScanned = true;
                state.lastActivityTick = now;
                return;
            }

            boolean openAir = structureContext.isOpenAir();
            boolean silenced = readSilenced(shooter);
            double radius = TaczAmmoLoudnessRules.effectiveRadius(rawLoudness, loudnessPercent, silenced, openAir);
            if (radius <= 0.0D) {
                return;
            }
            if (!tryStartScan(now)) {
                return;
            }
            state.lastScanTick = now;
            state.hasScanned = true;
            state.lastActivityTick = now;

            boolean triggerNeutralAggro = TaczAmmoLoudnessRules.triggersNearestNeutralAggro(
                    rawLoudness, loudnessPercent, silenced, openAir);
            NeutralTracker neutrals = triggerNeutralAggro ? new NeutralTracker(shooter) : null;

            // Scan 1 — world-space mobs around the world-projected sound origin (world coordinates).
            scanArea(level, shooter, soundWorld, radius,
                    mob -> !sable || !TaczGunshotSableBridge.isInSubLevel(mob),
                    Mob::blockPosition, structureContext,
                    !shooterInSubLevel, soundWorld, neutrals);

            // Scan 2 — mobs inside the same Sable sub-level as the shooter (plot coordinates only).
            if (shooterInSubLevel) {
                scanArea(level, shooter, shooter.position(), radius,
                        mob -> TaczGunshotSableBridge.isInSameSubLevel(shooter, mob),
                        mob -> BlockPos.containing(SableWorldPosition.project(level, mob.position())),
                        structureContext,
                        true, shooter.position(), neutrals);
            }

            if (neutrals != null) {
                neutrals.angerNearest();
            }
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                DimBlend.LOGGER.warn("[dimblend_experience] TaCZ gunshot mob reaction handler failed ({})",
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
            if ((!state.hasScanned && !state.hasFiredGameEvent) || nowTick - state.lastActivityTick > STALE_TICKS) {
                iterator.remove();
            }
        }
    }

    /** 枪声在 world 逻辑坐标里的位置：射击者在 Sable 子层级里则按 logicalPose 投影，否则原样。 */
    private static Vec3 worldSoundOrigin(ServerLevel level, LivingEntity shooter) {
        return SableWorldPosition.project(level, shooter.position());
    }

    /**
     * 以 {@code center} 为圆心扫一次生物：一次 AABB 查询拿到半径内全部 {@link PathfinderMob}，
     * 再按 {@link TaczGunshotAttractRules#classify} 分成敌对（吸引）/ 被动（驱散）/ 中立（仅收集候选）。
     *
     * @param spaceFilter        只保留与本次扫描同坐标系的怪（world 系或同一子层级）
     * @param shooterInSameSpace 射击者是否与这批怪在同一坐标系（跨系时敌对怪只能调查，不能 LOS/aggro）
     * @param navTarget          怪要去「调查」或逃离的目标基准点（与怪自身同一坐标系）
     * @param neutrals           仅当本发满足 {@code !silenced && postSilencer > 128} 时非空
     */
    private static void scanArea(ServerLevel level, LivingEntity shooter, Vec3 center, double radius,
            Predicate<PathfinderMob> spaceFilter, Function<PathfinderMob, BlockPos> mobWorldPosFn,
            TaczGunshotStructureLocator.ScanContext structureContext,
            boolean shooterInSameSpace, Vec3 navTarget,
            @Nullable NeutralTracker neutrals) {
        double radiusSq = radius * radius;
        AABB box = AABB.ofSize(center, radius * 2.0D, radius * 2.0D, radius * 2.0D);
        List<PathfinderMob> candidates = level.getEntitiesOfClass(PathfinderMob.class, box,
                mob -> mob != shooter
                        && mob.isAlive()
                        && !mob.isRemoved()
                        && !mob.isNoAi()
                        && spaceFilter.test(mob)
                        && mob.position().distanceToSqr(center) <= radiusSq);
        if (candidates.isEmpty()) {
            return;
        }
        candidates.sort(Comparator.comparingDouble(mob -> mob.position().distanceToSqr(center)));

        List<PathfinderMob> hostiles = new ArrayList<>();
        List<PathfinderMob> passives = new ArrayList<>();
        for (PathfinderMob mob : candidates) {
            TaczGunshotAttractRules.MobKind kind = classifyMob(mob);
            if (kind == TaczGunshotAttractRules.MobKind.IGNORED) {
                continue;
            }
            if (kind == TaczGunshotAttractRules.MobKind.NEUTRAL
                    && (neutrals == null || !canAnger(mob, shooter))) {
                continue;
            }
            if (!structureContext.allowsMobReaction(mobWorldPosFn.apply(mob))) {
                continue;
            }
            switch (kind) {
                case HOSTILE -> hostiles.add(mob);
                case PASSIVE -> passives.add(mob);
                case NEUTRAL -> {
                    double distanceSq = mob.position().distanceToSqr(center);
                    if (TaczGunshotAttractRules.withinNeutralSearchRadius(Math.sqrt(distanceSq))) {
                        neutrals.offer(mob, distanceSq);
                    }
                }
                case IGNORED -> {
                }
            }
        }

        int hostileCount = TaczGunshotAttractRules.capMobCount(hostiles.size());
        for (int i = 0; i < hostileCount; i++) {
            processHostile(hostiles.get(i), shooter, center, radius, shooterInSameSpace, navTarget);
        }
        int passiveCount = TaczGunshotAttractRules.capMobCount(passives.size());
        for (int i = 0; i < passiveCount; i++) {
            scatterPassive(passives.get(i), navTarget);
        }
    }

    private static TaczGunshotAttractRules.MobKind classifyMob(PathfinderMob mob) {
        boolean neutral = mob instanceof NeutralMob;
        boolean enemy = mob instanceof Enemy;
        boolean tame = mob instanceof TamableAnimal tamable && tamable.isTame();
        boolean playerGolem = mob instanceof IronGolem golem && golem.isPlayerCreated();
        boolean villager = mob instanceof AbstractVillager;
        return TaczGunshotAttractRules.classify(neutral, enemy, true,
                mob.isAlive(), mob.isNoAi(), isBoss(mob), mob.isBaby(), tame, playerGolem, villager);
    }

    /**
     * 半径 2 格内全口径近距中立生物激怒（对称支持 Sable 跨空间 world↔plot / plot↔plot 与非 Sable 世界）：
     * 粗筛盒外扩 {@link TaczGunshotAttractRules#CLOSE_RANGE_BROAD_PHASE_PADDING} 保证精确 {@code 2.0} 格边界
     * （含正上方 {@code (0, +2.0, 0)}）不因严格 AABB 相交丢失，随后按精确平方距离 {@code <= 4.0} 收口。
     */
    private static void angerCloseRangeNeutrals(ServerLevel level, LivingEntity shooter, boolean sable,
            Vec3 soundWorld) {
        double radius = TaczGunshotAttractRules.CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS;
        List<Mob> nearby;
        if (sable) {
            nearby = TaczGunshotSableBridge.collectMobsWithinPhysicalRadius(level, shooter, soundWorld,
                    radius, TaczGunshotAttractRules.CLOSE_RANGE_BROAD_PHASE_PADDING);
        } else {
            Vec3 origin = shooter.position();
            double halfExtent = TaczGunshotAttractRules.closeRangeBroadPhaseHalfExtent(radius);
            AABB box = AABB.ofSize(origin, halfExtent * 2.0D, halfExtent * 2.0D, halfExtent * 2.0D);
            nearby = level.getEntitiesOfClass(Mob.class, box,
                    mob -> mob != shooter
                            && mob.isAlive()
                            && !mob.isRemoved()
                            && TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(
                                    mob.position().distanceToSqr(origin)));
        }
        for (Mob mob : nearby) {
            if (canAngerCloseRangeNeutral(mob)) {
                angerCloseRangeNeutral(mob, shooter);
            }
        }
    }

    /** 2 格近距中立激怒的目标资格判定（完整覆盖原版/三方中立反击生物与战斗幼体）。 */
    private static boolean canAngerCloseRangeNeutral(Mob mob) {
        boolean closeRangeNeutral = isCloseRangeNeutralMob(mob);
        boolean combatIncapableBaby = mob.isBaby() && (mob instanceof PolarBear || mob instanceof Piglin);
        boolean tame = (mob instanceof TamableAnimal tamable && tamable.isTame())
                || (mob instanceof AbstractHorse horse && horse.isTamed());
        boolean playerGolem = mob instanceof IronGolem golem && golem.isPlayerCreated();
        return TaczGunshotAttractRules.canAngerCloseRangeNeutral(closeRangeNeutral, mob.isAlive(),
                mob.isNoAi(), isBoss(mob), combatIncapableBaby, tame, playerGolem, cannotAttackNow(mob));
    }

    private static boolean cannotAttackNow(Mob mob) {
        return mob instanceof Bee bee && bee.hasStung();
    }

    private static boolean isCloseRangeNeutralMob(Mob mob) {
        return mob instanceof NeutralMob
                || mob instanceof Panda
                || mob instanceof Llama
                || mob instanceof Dolphin
                || mob instanceof Spider
                || mob instanceof Piglin;
    }

    /** 对近距够格中立生物施加真实敌对态（含 Brain 驱动的成年猪灵）。 */
    private static void angerCloseRangeNeutral(Mob mob, LivingEntity shooter) {
        if (mob instanceof Piglin piglin) {
            if (Sensor.isEntityAttackableIgnoringLineOfSight(piglin, shooter)) {
                Brain<Piglin> brain = piglin.getBrain();
                brain.eraseMemory(MemoryModuleType.CELEBRATE_LOCATION);
                brain.eraseMemory(MemoryModuleType.DANCING);
                brain.eraseMemory(MemoryModuleType.ADMIRING_ITEM);
                brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
                if (shooter instanceof Player) {
                    brain.setMemoryWithExpiry(MemoryModuleType.ADMIRING_DISABLED, true, 400L);
                }
                brain.setMemoryWithExpiry(MemoryModuleType.ANGRY_AT, shooter.getUUID(), 600L);
                brain.setMemory(MemoryModuleType.ATTACK_TARGET, shooter);
            }
            return;
        }
        angerNeutral(mob, shooter);
    }

    /** 中立生物够不够格被这一发激怒（已敌对、幼年、已驯服、玩家建造铁傀儡、已蜇人蜜蜂一律排除）。 */
    private static boolean canAnger(Mob mob, LivingEntity shooter) {
        if (!(mob instanceof NeutralMob neutral)) {
            return false;
        }
        boolean alreadyHostile = mob.getTarget() != null || neutral.isAngryAt(shooter);
        boolean tame = mob instanceof TamableAnimal tamable && tamable.isTame();
        boolean playerGolem = mob instanceof IronGolem golem && golem.isPlayerCreated();
        return TaczGunshotAttractRules.canAngerNeutral(mob.isAlive(), mob.isNoAi(), mob.isBaby(),
                alreadyHostile, tame, playerGolem, cannotAttackNow(mob));
    }

    private static void processHostile(PathfinderMob mob, LivingEntity shooter, Vec3 center, double radius,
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

    /** 被动生物驱散：优先用原版 {@code DefaultRandomPos.getPosAway} 找远离声源的安全落点，失败则沿反方向兜底。 */
    private static void scatterPassive(PathfinderMob mob, Vec3 soundCenter) {
        Vec3 away = DefaultRandomPos.getPosAway(mob, TaczGunshotAttractRules.PASSIVE_FLEE_HORIZONTAL,
                TaczGunshotAttractRules.PASSIVE_FLEE_VERTICAL, soundCenter);
        if (away == null) {
            away = fallbackAwayPoint(mob, soundCenter);
        }
        mob.getNavigation().moveTo(away.x, away.y, away.z, TaczGunshotAttractRules.PASSIVE_FLEE_SPEED);
    }

    /** 兜底逃跑点：从怪的位置沿「远离声源」的水平方向直走 {@code PASSIVE_FLEE_FALLBACK_DISTANCE} 格。 */
    private static Vec3 fallbackAwayPoint(PathfinderMob mob, Vec3 soundCenter) {
        Vec3 pos = mob.position();
        double dx = pos.x - soundCenter.x;
        double dz = pos.z - soundCenter.z;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            double angle = mob.getRandom().nextDouble() * Math.PI * 2.0D;
            dx = Math.cos(angle);
            dz = Math.sin(angle);
        } else {
            dx /= length;
            dz /= length;
        }
        double step = TaczGunshotAttractRules.PASSIVE_FLEE_FALLBACK_DISTANCE;
        return new Vec3(pos.x + dx * step, pos.y, pos.z + dz * step);
    }

    private static boolean isBoss(Mob mob) {
        // 挡 wither / warden 及 neoforge:bosses 标签里的 Boss。
        return mob.getType().is(Tags.EntityTypes.BOSSES)
                || mob instanceof WitherBoss
                || mob instanceof Warden;
    }

    /**
     * 该敌对怪的 {@code setTarget(LivingEntity)} 是否真的有效：{@code AbstractPiglin}（猪灵/猪灵蛮兵）、
     * {@code Hoglin}、{@code Zoglin}、{@code Breeze} 的 {@code getTarget()} 读 brain 的
     * {@code ATTACK_TARGET} 记忆而不是 {@code Mob.target} 字段，写字段无效 → 这些怪只走「调查」。
     */
    private static boolean supportsDirectTarget(PathfinderMob mob) {
        return !(mob instanceof AbstractPiglin)
                && !(mob instanceof Hoglin)
                && !(mob instanceof Zoglin)
                && !(mob instanceof Breeze);
    }

    // ---- TaCZ 枪械 / 弹药 / 消音反射 ----

    private static boolean isTaczGun(ItemStack gunStack) {
        resolveRefs();
        if (getIGunOrNullMethod == null) {
            return false;
        }
        try {
            return getIGunOrNullMethod.invoke(null, gunStack) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 从开火事件携带的枪械物品栈解析弹药 id：
     * {@code IGun.getIGunOrNull(gunStack) → getGunId(gunStack) → TimelessAPI.getCommonGunIndex(gunId)
     * → CommonGunIndex.getGunData() → GunData.getAmmoId()}。任何一步失败返回 null。
     */
    @Nullable
    private static ResourceLocation readAmmoId(ItemStack gunStack) {
        resolveRefs();
        if (getIGunOrNullMethod == null || getGunIdMethod == null || getCommonGunIndexMethod == null
                || getGunDataMethod == null || gunDataGetAmmoIdMethod == null) {
            return null;
        }
        try {
            Object gun = getIGunOrNullMethod.invoke(null, gunStack);
            if (gun == null) {
                return null;
            }
            Object gunIdObj = getGunIdMethod.invoke(gun, gunStack);
            if (!(gunIdObj instanceof ResourceLocation gunId)) {
                return null;
            }
            Object indexOptObj = getCommonGunIndexMethod.invoke(null, gunId);
            if (!(indexOptObj instanceof Optional<?> indexOpt) || indexOpt.isEmpty()) {
                return null;
            }
            Object index = indexOpt.get();
            if (index == null) {
                return null;
            }
            Object gunData = getGunDataMethod.invoke(index);
            if (gunData == null) {
                return null;
            }
            Object ammoId = gunDataGetAmmoIdMethod.invoke(gunData);
            return ammoId instanceof ResourceLocation id ? id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 读 TaCZ 消音状态：{@code IGunOperator.fromLivingEntity(shooter).getCacheProperty()
     * .getCache(SilenceModifier.ID)} 返回 {@code Pair<Integer, Boolean>}，{@code right()} 即
     * {@code use_silence_sound}（任一附件为 true 即 true，权威等价于「当前装了消音器」）。
     * 任何一步失败都按未消音处理。
     */
    private static boolean readSilenced(LivingEntity shooter) {
        resolveRefs();
        if (fromLivingEntityMethod == null || getCachePropertyMethod == null || getCacheMethod == null
                || pairRightMethod == null) {
            return false;
        }
        try {
            Object operator = fromLivingEntityMethod.invoke(null, shooter);
            if (operator == null) {
                return false;
            }
            Object cacheProperty = getCachePropertyMethod.invoke(operator);
            if (cacheProperty == null) {
                return false;
            }
            String silenceId = silenceIdField != null ? (String) silenceIdField.get(null) : SILENCE_ID_FALLBACK;
            if (silenceId == null) {
                silenceId = SILENCE_ID_FALLBACK;
            }
            Object pair = getCacheMethod.invoke(cacheProperty, silenceId);
            if (pair == null) {
                return false;
            }
            return Boolean.TRUE.equals(pairRightMethod.invoke(pair));
        } catch (Throwable t) {
            return false;
        }
    }

    private static synchronized void resolveRefs() {
        if (refsResolved) {
            return;
        }
        refsResolved = true;
        Method fromLivingEntity = null;
        Method getCacheProperty = null;
        Method getCache = null;
        Field silenceId = null;
        Method pairRight = null;
        Method getIGunOrNull = null;
        Method getGunId = null;
        Method getCommonGunIndex = null;
        Method getGunData = null;
        Method gunDataGetAmmoId = null;
        try {
            Class<?> operatorClass = Class.forName(GUN_OPERATOR_CLASS);
            Class<?> cacheClass = Class.forName(ATTACHMENT_CACHE_PROPERTY_CLASS);
            Class<?> pairClass = Class.forName(FASTUTIL_PAIR_CLASS);
            fromLivingEntity = operatorClass.getMethod("fromLivingEntity", LivingEntity.class);
            getCacheProperty = operatorClass.getMethod("getCacheProperty");
            getCache = cacheClass.getMethod("getCache", String.class);
            pairRight = pairClass.getMethod("right");
            try {
                silenceId = Class.forName(SILENCE_MODIFIER_CLASS).getField("ID");
            } catch (Throwable ignored) {
                silenceId = null; // fall back to the compile-time literal "silence"
            }

            Class<?> gunClass = Class.forName(GUN_CLASS);
            getIGunOrNull = gunClass.getMethod("getIGunOrNull", ItemStack.class);
            getGunId = gunClass.getMethod("getGunId", ItemStack.class);
            getCommonGunIndex = Class.forName(TIMELESS_API_CLASS)
                    .getMethod("getCommonGunIndex", ResourceLocation.class);
            getGunData = Class.forName(GUN_INDEX_CLASS).getMethod("getGunData");
            gunDataGetAmmoId = Class.forName(GUN_DATA_CLASS).getMethod("getAmmoId");
        } catch (Throwable t) {
            fromLivingEntity = null;
            getCacheProperty = null;
            getCache = null;
            silenceId = null;
            pairRight = null;
            getIGunOrNull = null;
            getGunId = null;
            getCommonGunIndex = null;
            getGunData = null;
            gunDataGetAmmoId = null;
        }
        fromLivingEntityMethod = fromLivingEntity;
        getCachePropertyMethod = getCacheProperty;
        getCacheMethod = getCache;
        silenceIdField = silenceId;
        pairRightMethod = pairRight;
        getIGunOrNullMethod = getIGunOrNull;
        getGunIdMethod = getGunId;
        getCommonGunIndexMethod = getCommonGunIndex;
        getGunDataMethod = getGunData;
        gunDataGetAmmoIdMethod = gunDataGetAmmoId;
    }

    private TaczGunshotMobAttract() {
    }
}