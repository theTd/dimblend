package dimblend.experience.compat.tacz;

import dimblend.experience.DimBlend;
import dimblend.experience.advancement.DblAdvancements;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * TaCZ 激光瞄准器「逗猫棒」服务端协调器（Batch 0101）：
 * <ul>
 *   <li>玩家主手持任意装有激光瞄准器（{@code AttachmentType.LASER}）的 TaCZ 枪械时，
 *       沿视线最远 32 格投射激光落点，并向附近（默认 16 格）的猫写入追光指令；</li>
 *   <li>实际移动、转向、防跟随传送、防流浪猫逃逸与到点停步全部交由 {@link LaserCatChaseGoal} 执行，
 *       并由 {@code SitWhenOrderedToGoalLaserMixin} 在追光窗口内暂停坐下目标——全程不篡改
 *       {@code TamableAnimal#orderedToSit}，卸载/重载不丢原坐下指令；</li>
 *   <li>仅在猫真正建立可达路径并开始追光时，向该玩家授予 DBL 专属成就「逗猫棒」
 *       （{@link DblAdvancements#CAT_TEASER}）。</li>
 * </ul>
 *
 * <p>零 TaCZ 编译期依赖：全部经反射访问 {@code IGun} / {@code AttachmentType} / {@code DefaultAssets} /
 * {@code IGunOperator}，与 {@link TaczGunshotMobAttract} 同型。</p>
 */
public final class TaczLaserCatTeaser {

    private static final String GUN_CLASS = "com.tacz.guns.api.item.IGun";
    private static final String ATTACHMENT_TYPE_CLASS = "com.tacz.guns.api.item.attachment.AttachmentType";
    private static final String DEFAULT_ASSETS_CLASS = "com.tacz.guns.api.DefaultAssets";
    private static final String GUN_OPERATOR_CLASS = "com.tacz.guns.api.entity.IGunOperator";

    private static final class CatLaserDirective {
        WeakReference<Cat> catRef;
        WeakReference<ServerPlayer> teasingPlayerRef;
        Vec3 targetPos;
        @Nullable
        Vec3 arrivedPos;
        long lastDirectedTick;
        boolean pursuitArmed;
        boolean goalRunning;

        CatLaserDirective(Cat cat, ServerPlayer player, Vec3 targetPos, long nowTick, boolean pursuitArmed) {
            this.catRef = new WeakReference<>(cat);
            this.teasingPlayerRef = new WeakReference<>(player);
            this.targetPos = targetPos;
            this.lastDirectedTick = nowTick;
            this.pursuitArmed = pursuitArmed;
        }
    }

    private static final Map<UUID, CatLaserDirective> ACTIVE_CATS = new HashMap<>();
    private static boolean registered;
    private static volatile boolean refsResolved;

    private static Method getIGunOrNullMethod;
    private static Method getAttachmentIdMethod;
    private static Method getBuiltInAttachmentIdMethod;
    private static Object laserAttachmentType;
    private static Method isEmptyAttachmentIdMethod;
    private static Method fromLivingEntityMethod;
    private static Method getSynIsAimingMethod;

    private TaczLaserCatTeaser() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(TaczLaserCatTeaser::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(TaczLaserCatTeaser::onServerTick);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> ACTIVE_CATS.clear());
    }

    // ---- 供 LaserCatChaseGoal 与 SitWhenOrderedToGoalLaserMixin 调用的状态查询与回调 ----

    /** 坐下目标是否应暂时让路给激光追光目标（只挂起 Goal，绝不修改 {@code orderedToSit}）。 */
    public static boolean isSitGoalSuspended(Cat cat) {
        if (cat == null || !(cat.level() instanceof ServerLevel level)) {
            return false;
        }
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null) {
            return false;
        }
        if (!isCatEligibleNow(cat)
                || TaczLaserCatRules.isDirectiveExpired(level.getGameTime(), state.lastDirectedTick)) {
            state.pursuitArmed = false;
            return false;
        }
        return state.pursuitArmed || state.goalRunning;
    }

    static boolean canStartPursuitGoal(Cat cat) {
        if (cat == null || !(cat.level() instanceof ServerLevel level)) {
            return false;
        }
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null || !state.pursuitArmed) {
            return false;
        }
        if (!isCatEligibleNow(cat)
                || TaczLaserCatRules.isDirectiveExpired(level.getGameTime(), state.lastDirectedTick)) {
            state.pursuitArmed = false;
            return false;
        }
        if (TaczLaserCatRules.hasArrived(cat.position().distanceToSqr(state.targetPos))) {
            state.arrivedPos = state.targetPos;
            state.pursuitArmed = false;
            return false;
        }
        return true;
    }

    static boolean canContinuePursuitGoal(Cat cat) {
        if (cat == null || !(cat.level() instanceof ServerLevel level)) {
            return false;
        }
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null || !state.pursuitArmed || !state.goalRunning) {
            return false;
        }
        if (!isCatEligibleNow(cat)
                || TaczLaserCatRules.isDirectiveExpired(level.getGameTime(), state.lastDirectedTick)) {
            state.pursuitArmed = false;
            return false;
        }
        if (TaczLaserCatRules.hasArrived(cat.position().distanceToSqr(state.targetPos))) {
            // GoalSelector 先跑 canContinueToUse 再跑 tick：若猫在两次 AI 评估之间踏入到达圈，
            // 必须在此处同步落盘 arrivedPos，避免 stop() 清空状态导致滞回死区失效。
            state.arrivedPos = state.targetPos;
            state.pursuitArmed = false;
            state.goalRunning = false;
            return false;
        }
        return true;
    }

    @Nullable
    static Vec3 getCurrentTarget(Cat cat) {
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        return state == null ? null : state.targetPos;
    }

    static void onPursuitStarted(Cat cat) {
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null) {
            return;
        }
        state.goalRunning = true;
        if (TaczLaserCatRules.shouldAwardAchievement(true)) {
            ServerPlayer player = state.teasingPlayerRef.get();
            if (player != null && player.isAlive() && !player.isRemoved()) {
                DblAdvancements.award(player, DblAdvancements.CAT_TEASER, DblAdvancements.CRITERION_LASER_TEASED_CAT);
            }
        }
    }

    static void onPursuitArrived(Cat cat, Vec3 arrivedAt) {
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null) {
            return;
        }
        state.arrivedPos = arrivedAt;
        state.pursuitArmed = false;
        state.goalRunning = false;
    }

    static void onPursuitFailed(Cat cat) {
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null) {
            return;
        }
        state.pursuitArmed = false;
        state.goalRunning = false;
    }

    static void onPursuitGoalStopped(Cat cat) {
        CatLaserDirective state = ACTIVE_CATS.get(cat.getUUID());
        if (state == null) {
            return;
        }
        state.goalRunning = false;
        state.pursuitArmed = false;
    }

    private static boolean isCatEligibleNow(Cat cat) {
        return TaczLaserCatRules.isCatEligible(
                cat.isAlive(), cat.isRemoved(), cat.isNoAi(), cat.isSleeping(), cat.isLeashed());
    }

    // ---- 服务端玩家射线扫描与周期回收 ----

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.tickCount % TaczLaserCatRules.SCAN_INTERVAL_TICKS != 0) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            return;
        }
        boolean holdingGun = isTaczGun(held);
        boolean hasLaser = holdingGun && hasLaserAttachment(held);
        boolean aiming = !TaczLaserCatRules.REQUIRE_ADS || isPlayerAiming(player);
        if (!TaczLaserCatRules.canTeaseWithGun(player.isAlive(), player.isSpectator(), holdingGun, hasLaser, aiming)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 target = raycastLaserTarget(level, player);
        if (target == null) {
            return;
        }
        boolean sable = ModList.get() != null && ModList.get().isLoaded("sable");
        double searchRadius = Math.max(1.0D, TaczLaserCatRules.CAT_SEARCH_RADIUS);
        double searchRadiusSq = searchRadius * searchRadius;
        Vec3 playerPos = player.position();
        AABB box = AABB.ofSize(playerPos, searchRadius * 2.0D, searchRadius * 2.0D, searchRadius * 2.0D)
                .minmax(AABB.ofSize(target, searchRadius * 2.0D, searchRadius * 2.0D, searchRadius * 2.0D));

        List<Cat> cats = level.getEntitiesOfClass(Cat.class, box, cat ->
                isCatEligibleNow(cat)
                        && (!sable || sameSableSpace(player, cat))
                        && (cat.position().distanceToSqr(playerPos) <= searchRadiusSq
                                || cat.position().distanceToSqr(target) <= searchRadiusSq));
        if (cats.isEmpty()) {
            return;
        }

        long now = level.getGameTime();
        for (Cat cat : cats) {
            directCat(cat, player, target, now);
        }
    }

    private static void directCat(Cat cat, ServerPlayer player, Vec3 target, long now) {
        CatLaserDirective existing = ACTIVE_CATS.get(cat.getUUID());
        double catToTargetSq = cat.position().distanceToSqr(target);
        if (existing == null) {
            boolean arm = TaczLaserCatRules.shouldArmPursuit(false, catToTargetSq, Double.POSITIVE_INFINITY);
            if (!arm) {
                return;
            }
            ACTIVE_CATS.put(cat.getUUID(), new CatLaserDirective(cat, player, target, now, true));
            return;
        }
        existing.catRef = new WeakReference<>(cat);
        existing.teasingPlayerRef = new WeakReference<>(player);
        existing.lastDirectedTick = now;

        if (existing.goalRunning || existing.pursuitArmed) {
            existing.targetPos = target;
            return;
        }
        boolean alreadyArrived = existing.arrivedPos != null;
        double moveSq = alreadyArrived ? target.distanceToSqr(existing.arrivedPos) : Double.POSITIVE_INFINITY;
        if (TaczLaserCatRules.shouldArmPursuit(alreadyArrived, catToTargetSq, moveSq)) {
            existing.targetPos = target;
            existing.arrivedPos = null;
            existing.pursuitArmed = true;
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE_CATS.isEmpty()) {
            return;
        }
        int tickCount = event.getServer().getTickCount();
        if (tickCount % 20 != 0) {
            return;
        }
        Iterator<Map.Entry<UUID, CatLaserDirective>> it = ACTIVE_CATS.entrySet().iterator();
        while (it.hasNext()) {
            CatLaserDirective state = it.next().getValue();
            Cat cat = state.catRef.get();
            if (cat == null || !cat.isAlive() || cat.isRemoved() || !(cat.level() instanceof ServerLevel level)) {
                it.remove();
                continue;
            }
            long now = level.getGameTime();
            if (TaczLaserCatRules.isDirectiveExpired(now, state.lastDirectedTick)) {
                state.pursuitArmed = false;
            }
            if (TaczLaserCatRules.shouldDropTracking(now, state.lastDirectedTick, state.goalRunning)) {
                it.remove();
            }
        }
    }

    @Nullable
    private static Vec3 raycastLaserTarget(ServerLevel level, ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(TaczLaserCatRules.MAX_POINT_DISTANCE));
        BlockHitResult hit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        Vec3 loc = hit.getLocation();
        if (loc.distanceToSqr(eye) > TaczLaserCatRules.MAX_POINT_DISTANCE * TaczLaserCatRules.MAX_POINT_DISTANCE + 1.0E-4D) {
            return null;
        }
        return loc;
    }

    private static boolean sameSableSpace(ServerPlayer player, Cat cat) {
        boolean playerInSub = TaczGunshotSableBridge.isInSubLevel(player);
        boolean catInSub = TaczGunshotSableBridge.isInSubLevel(cat);
        if (!playerInSub && !catInSub) {
            return true;
        }
        return playerInSub && catInSub && TaczGunshotSableBridge.isInSameSubLevel(player, cat);
    }

    // ---- TaCZ 反射查询 ----

    private static boolean isTaczGun(ItemStack stack) {
        resolveRefs();
        if (getIGunOrNullMethod == null) {
            return false;
        }
        try {
            return getIGunOrNullMethod.invoke(null, stack) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean hasLaserAttachment(ItemStack stack) {
        resolveRefs();
        if (getIGunOrNullMethod == null || laserAttachmentType == null || isEmptyAttachmentIdMethod == null) {
            return false;
        }
        try {
            Object gun = getIGunOrNullMethod.invoke(null, stack);
            if (gun == null) {
                return false;
            }
            if (getAttachmentIdMethod != null) {
                Object id = getAttachmentIdMethod.invoke(gun, stack, laserAttachmentType);
                if (id instanceof ResourceLocation rl && !Boolean.TRUE.equals(isEmptyAttachmentIdMethod.invoke(null, rl))) {
                    return true;
                }
            }
            if (getBuiltInAttachmentIdMethod != null) {
                Object builtIn = getBuiltInAttachmentIdMethod.invoke(gun, stack, laserAttachmentType);
                if (builtIn instanceof ResourceLocation rl
                        && !Boolean.TRUE.equals(isEmptyAttachmentIdMethod.invoke(null, rl))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isPlayerAiming(ServerPlayer player) {
        resolveRefs();
        if (fromLivingEntityMethod == null || getSynIsAimingMethod == null) {
            return true;
        }
        try {
            Object op = fromLivingEntityMethod.invoke(null, player);
            return op != null && Boolean.TRUE.equals(getSynIsAimingMethod.invoke(op));
        } catch (Throwable t) {
            return false;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static synchronized void resolveRefs() {
        if (refsResolved) {
            return;
        }
        refsResolved = true;
        try {
            Class<?> gunClass = Class.forName(GUN_CLASS);
            Class<?> typeClass = Class.forName(ATTACHMENT_TYPE_CLASS);
            Class<?> defaultsClass = Class.forName(DEFAULT_ASSETS_CLASS);
            getIGunOrNullMethod = gunClass.getMethod("getIGunOrNull", ItemStack.class);
            getAttachmentIdMethod = gunClass.getMethod("getAttachmentId", ItemStack.class, typeClass);
            try {
                getBuiltInAttachmentIdMethod = gunClass.getMethod("getBuiltInAttachmentId", ItemStack.class, typeClass);
            } catch (NoSuchMethodException ignored) {
                getBuiltInAttachmentIdMethod = null;
            }
            laserAttachmentType = Enum.valueOf(typeClass.asSubclass(Enum.class), "LASER");
            isEmptyAttachmentIdMethod = defaultsClass.getMethod("isEmptyAttachmentId", ResourceLocation.class);
            try {
                Class<?> opClass = Class.forName(GUN_OPERATOR_CLASS);
                fromLivingEntityMethod = opClass.getMethod("fromLivingEntity", LivingEntity.class);
                getSynIsAimingMethod = opClass.getMethod("getSynIsAiming");
            } catch (Throwable ignored) {
                fromLivingEntityMethod = null;
                getSynIsAimingMethod = null;
            }
        } catch (Throwable t) {
            DimBlend.LOGGER.warn("[dimblend_experience] TaCZ laser cat teaser disabled: {}", t.toString());
            getIGunOrNullMethod = null;
            getAttachmentIdMethod = null;
            getBuiltInAttachmentIdMethod = null;
            laserAttachmentType = null;
            isEmptyAttachmentIdMethod = null;
        }
    }
}
