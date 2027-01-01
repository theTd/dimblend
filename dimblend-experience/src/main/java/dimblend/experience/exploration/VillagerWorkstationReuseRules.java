package dimblend.experience.exploration;

import net.minecraft.world.entity.npc.VillagerProfession;

/**
 * 村民获得职业后释放职业砖块 POI 复用的纯规则与策略开关（Batch 0101）。
 *
 * <p>决策页 Q6（{@code villager_workstation_reuse}）可通过切换 {@link #POLICY} 即时调整释放时机。</p>
 */
public final class VillagerWorkstationReuseRules {

    public enum ReusePolicy {
        /** 默认（Q6 推荐）：村民一获得职业立刻释放工作站 POI 名额，且不因释放名额而失业。 */
        RELEASE_IMMEDIATELY_ON_PROFESSION,
        /** 备选 B：仅在职业锁定后（旋转维度大师收编 / 交易过一次）才释放工作站名额。 */
        RELEASE_AFTER_LOCK_ONLY
    }

    public static volatile ReusePolicy POLICY = ReusePolicy.RELEASE_IMMEDIATELY_ON_PROFESSION;

    private VillagerWorkstationReuseRules() {
    }

    /** 该职业是否为需要占用工作站的真实职业（排除无业与傻子）。 */
    public static boolean isWorkstationProfession(VillagerProfession profession) {
        return profession != null
                && profession != VillagerProfession.NONE
                && profession != VillagerProfession.NITWIT;
    }

    /**
     * 判断村民当前是否应立刻释放其工作站 POI 占用名额，使其他无业村民可以重复获取同一块职业砖块。
     *
     * @param profession       当前职业
     * @param alreadyReleased  本村民是否已释放过（防重复释放偷走其他村民名额）
     * @param lockedMaster     是否已被旋转维度大师规则收编
     * @param villagerXp       村民交易经验（&gt;0 表示至少交易过一次）
     * @param level            村民职业等级（&gt;1 表示已升级锁定）
     */
    public static boolean shouldReleaseWorkstationTicket(VillagerProfession profession, boolean alreadyReleased,
            boolean lockedMaster, int villagerXp, int level, ReusePolicy policy) {
        if (alreadyReleased || !isWorkstationProfession(profession)) {
            return false;
        }
        ReusePolicy effective = policy == null ? ReusePolicy.RELEASE_IMMEDIATELY_ON_PROFESSION : policy;
        return switch (effective) {
            case RELEASE_IMMEDIATELY_ON_PROFESSION -> true;
            case RELEASE_AFTER_LOCK_ONLY -> lockedMaster || villagerXp > 0 || level > 1;
        };
    }

    /**
     * 判断已释放工作站名额的村民是否应跳过原版 {@code ResetProfession}（防止无工作站或工作站被拆后退回无业，
     * 同时在 {@code tryStart} 前即拦截，避免每 tick 反复取消 {@code setVillagerData} 与空转 {@code refreshBrain}）。
     */
    public static boolean shouldBlockProfessionReset(boolean baby, VillagerProfession profession,
            boolean workstationPoiReleased, boolean lockedMaster, ReusePolicy policy) {
        if (baby || !isWorkstationProfession(profession)) {
            return false;
        }
        if (lockedMaster) {
            return true;
        }
        ReusePolicy effective = policy == null ? ReusePolicy.RELEASE_IMMEDIATELY_ON_PROFESSION : policy;
        return workstationPoiReleased && effective == ReusePolicy.RELEASE_IMMEDIATELY_ON_PROFESSION;
    }

    /**
     * 判断已释放工作站名额的在职村民是否应跳过原版 {@code AcquirePoi(JOB_SITE / POTENTIAL_JOB_SITE)}，
     * 避免工作站被拆再放或记忆被擦除后重新抢占工作站 POI 名额却不再触发 {@code setVillagerData} 导致永久占坑。
     */
    public static boolean shouldSkipJobSiteAcquisition(boolean baby, VillagerProfession profession,
            boolean workstationPoiReleased) {
        return !baby && workstationPoiReleased && isWorkstationProfession(profession);
    }

    /**
     * 判断已释放工作站名额的在职村民是否应退出原版工作站竞争（{@code PoiCompetitorScan} 与
     * {@code YieldJobSite}），既不与同站已转职村民互相踢掉 {@code JOB_SITE}，也不截胡正在走向同一工作站的无业村民。
     */
    public static boolean shouldIgnoreWorkstationCompetition(VillagerProfession profession,
            boolean workstationPoiReleased) {
        return workstationPoiReleased && isWorkstationProfession(profession);
    }

    /**
     * 判断村民死亡或站点失效调用 {@code releasePoi(JOB_SITE)} 时是否必须跳过释放，
     * 防止已释放名额的村民二次 release 误扣其他正在使用或走向该工作站村民的名额。
     */
    public static boolean shouldSuppressJobSitePoiRelease(boolean workstationPoiReleased) {
        return workstationPoiReleased;
    }

    /**
     * 判断 {@code AssignProfessionFromJobSite} 尝试完成后，是否应当把已释放标记复位并立即释放刚转入的新名额：
     * <ul>
     *   <li>若尝试失败（例如距潜在工作站 &gt; 2 格），必须返回 {@code false} 并完整保留原有释放标记与职业；</li>
     *   <li>若尝试成功且原职业为 {@code NONE}，原版已在 {@code setVillagerData} 中完成首次释放，此处返回 {@code false} 避免二次释放；</li>
     *   <li>仅当已有职业（{@code profBefore != NONE}）的村民确实把 {@code POTENTIAL_JOB_SITE} 转成了匹配的 {@code JOB_SITE}，
     *       才返回 {@code true} 复位旧标记并释放这笔新认领的真实 POI 名额。</li>
     * </ul>
     */
    public static boolean shouldResetAndReleaseAfterReassignment(boolean started, boolean hadPotentialBefore,
            boolean potentialErasedAfter, boolean jobSiteMatchesPotential, VillagerProfession profBefore) {
        return started
                && hadPotentialBefore
                && potentialErasedAfter
                && jobSiteMatchesPotential
                && isWorkstationProfession(profBefore);
    }
}
