package dimblend.experience.exploration;

import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.protocol.game.DebugPackets;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;

/**
 * Batch 0101 村民职业砖块复用服务端运行时助手（普通包，供 Mixin 与规则类共用）：
 * <ul>
 *   <li>释放已转职村民的 {@code JOB_SITE} POI 占用名额，并持久化 {@code WORKSTATION_POI_RELEASED}；</li>
 *   <li>为 {@code AcquirePoi(JOB_SITE/POTENTIAL_JOB_SITE)}、{@code ResetProfession}、
 *       {@code PoiCompetitorScan}、{@code AssignProfessionFromJobSite} 提供干净的 {@link BehaviorControl} 门控包装，
 *       彻底杜绝同站竞争、截胡无业村民、工作站拆装重抢占坑与死亡误扣他人名额。</li>
 * </ul>
 */
public final class VillagerWorkstationReuseHelper {

    private VillagerWorkstationReuseHelper() {
    }

    public static boolean isLockedMaster(Villager villager) {
        return !villager.getData(ExplorationAttachments.VILLAGER_PROFESSION.get()).isEmpty();
    }

    public static boolean hasReleasedWorkstation(Villager villager) {
        return villager.getData(ExplorationAttachments.WORKSTATION_POI_RELEASED.get());
    }

    public static boolean shouldBlockProfessionReset(Villager villager) {
        return VillagerWorkstationReuseRules.shouldBlockProfessionReset(
                villager.isBaby(),
                villager.getVillagerData().getProfession(),
                hasReleasedWorkstation(villager),
                isLockedMaster(villager),
                VillagerWorkstationReuseRules.POLICY);
    }

    public static boolean shouldSkipJobSiteAcquisition(Villager villager) {
        return VillagerWorkstationReuseRules.shouldSkipJobSiteAcquisition(
                villager.isBaby(),
                villager.getVillagerData().getProfession(),
                hasReleasedWorkstation(villager));
    }

    public static boolean shouldIgnoreWorkstationCompetition(Villager villager) {
        return VillagerWorkstationReuseRules.shouldIgnoreWorkstationCompetition(
                villager.getVillagerData().getProfession(),
                hasReleasedWorkstation(villager));
    }

    /**
     * 若村民满足当前策略的释放条件，立即释放其 {@code JOB_SITE} 对应的 POI 名额一次并打标。
     * 若该村民没有 {@code JOB_SITE} 记忆（例如指令/结构直接生成且尚未认领站点），不会误打标。
     */
    public static boolean tryReleaseWorkstationIfEligible(ServerLevel level, Villager villager) {
        VillagerData data = villager.getVillagerData();
        boolean lockedMaster = isLockedMaster(villager);
        boolean alreadyReleased = hasReleasedWorkstation(villager);
        if (!VillagerWorkstationReuseRules.shouldReleaseWorkstationTicket(
                data.getProfession(), alreadyReleased, lockedMaster,
                villager.getVillagerXp(), data.getLevel(), VillagerWorkstationReuseRules.POLICY)) {
            return false;
        }
        return releaseJobSiteTicketOnce(level, villager);
    }

    /** 释放当前 {@code JOB_SITE} 的 POI 名额（校验 POI 类型匹配当前职业，且最多执行一次）。 */
    public static boolean releaseJobSiteTicketOnce(ServerLevel level, Villager villager) {
        Optional<GlobalPos> jobSiteOpt = villager.getBrain().getMemory(MemoryModuleType.JOB_SITE);
        if (jobSiteOpt.isEmpty()) {
            return false;
        }
        GlobalPos globalPos = jobSiteOpt.get();
        MinecraftServer server = level.getServer();
        ServerLevel targetLevel = server.getLevel(globalPos.dimension());
        if (targetLevel == null) {
            return false;
        }
        PoiManager poiManager = targetLevel.getPoiManager();
        var poiType = poiManager.getType(globalPos.pos());
        if (poiType.isEmpty()
                || !villager.getVillagerData().getProfession().heldJobSite().test(poiType.get())) {
            return false;
        }
        poiManager.release(globalPos.pos());
        DebugPackets.sendPoiTicketCountPacket(targetLevel, globalPos.pos());
        villager.setData(ExplorationAttachments.WORKSTATION_POI_RELEASED.get(), true);
        return true;
    }

    /** 包装工作站 {@code AcquirePoi}：已释放工作站名额的在职村民不再通过常规 AI 抢占新 POI 名额。 */
    public static BehaviorControl<PathfinderMob> wrapAcquireJobSite(BehaviorControl<PathfinderMob> delegate) {
        return new GatedBehaviorControl<>(delegate, mob -> !(mob instanceof Villager v) || !shouldSkipJobSiteAcquisition(v));
    }

    /** 包装 {@code ResetProfession}：在 {@code tryStart} 前直接拦截，杜绝每 tick 取消与 {@code refreshBrain} 空转。 */
    public static BehaviorControl<Villager> wrapResetProfession(BehaviorControl<Villager> delegate) {
        return new GatedBehaviorControl<>(delegate, villager -> !shouldBlockProfessionReset(villager));
    }

    /** 包装 {@code PoiCompetitorScan}：已释放名额的村民不再发起同站竞争。 */
    public static BehaviorControl<Villager> wrapPoiCompetitorScan(BehaviorControl<Villager> delegate) {
        return new GatedBehaviorControl<>(delegate, villager -> !shouldIgnoreWorkstationCompetition(villager));
    }

    /**
     * 包装 {@code AssignProfessionFromJobSite}：覆盖“已有职业的村民（例如结构自带职业或旧存档遗留
     * {@code POTENTIAL_JOB_SITE}）认领站点时不调用 {@code setVillagerData}”的边界路径，
     * 确保其刚刚从 {@code POTENTIAL_JOB_SITE} 转入 {@code JOB_SITE} 的真实名额按规则释放且绝不二次释放。
     */
    public static BehaviorControl<Villager> wrapAssignProfessionFromJobSite(BehaviorControl<Villager> delegate) {
        return new BehaviorControl<>() {
            @Override
            public Behavior.Status getStatus() {
                return delegate.getStatus();
            }

            @Override
            public boolean tryStart(ServerLevel level, Villager villager, long gameTime) {
                Optional<GlobalPos> potentialBefore = villager.getBrain().getMemory(MemoryModuleType.POTENTIAL_JOB_SITE);
                boolean hadPotential = potentialBefore.isPresent();
                VillagerProfession profBefore = villager.getVillagerData().getProfession();
                // 严禁在 delegate.tryStart 成功前提前清除 WORKSTATION_POI_RELEASED：
                // 若村民距离目标工作站 > 2 格导致 tryStart 返回 false，必须完整保留原释放标记与职业。
                boolean started = delegate.tryStart(level, villager, gameTime);
                if (!started || !hadPotential) {
                    return started;
                }
                boolean potentialErased = villager.getBrain().getMemory(MemoryModuleType.POTENTIAL_JOB_SITE).isEmpty();
                boolean jobSiteMatches = villager.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                        .filter(potentialBefore.get()::equals)
                        .isPresent();
                if (VillagerWorkstationReuseRules.shouldResetAndReleaseAfterReassignment(
                        started, true, potentialErased, jobSiteMatches, profBefore)) {
                    // 已有职业的村民不会在 delegate 内调 setVillagerData，确认新名额已实际转入 JOB_SITE 后
                    // 再清除旧标记并立刻按策略释放这一次刚认领的真实 POI 名额。
                    villager.setData(ExplorationAttachments.WORKSTATION_POI_RELEASED.get(), false);
                    tryReleaseWorkstationIfEligible(level, villager);
                }
                return true;
            }

            @Override
            public void tickOrStop(ServerLevel level, Villager villager, long gameTime) {
                delegate.tickOrStop(level, villager, gameTime);
            }

            @Override
            public void doStop(ServerLevel level, Villager villager, long gameTime) {
                delegate.doStop(level, villager, gameTime);
            }

            @Override
            public String debugString() {
                return delegate.debugString();
            }
        };
    }

    private static final class GatedBehaviorControl<E extends net.minecraft.world.entity.LivingEntity>
            implements BehaviorControl<E> {
        private final BehaviorControl<E> delegate;
        private final java.util.function.Predicate<E> allowStart;

        private GatedBehaviorControl(BehaviorControl<E> delegate, java.util.function.Predicate<E> allowStart) {
            this.delegate = delegate;
            this.allowStart = allowStart;
        }

        @Override
        public Behavior.Status getStatus() {
            return delegate.getStatus();
        }

        @Override
        public boolean tryStart(ServerLevel level, E entity, long gameTime) {
            if (!allowStart.test(entity)) {
                return false;
            }
            return delegate.tryStart(level, entity, gameTime);
        }

        @Override
        public void tickOrStop(ServerLevel level, E entity, long gameTime) {
            delegate.tickOrStop(level, entity, gameTime);
        }

        @Override
        public void doStop(ServerLevel level, E entity, long gameTime) {
            delegate.doStop(level, entity, gameTime);
        }

        @Override
        public String debugString() {
            return delegate.debugString();
        }
    }
}
