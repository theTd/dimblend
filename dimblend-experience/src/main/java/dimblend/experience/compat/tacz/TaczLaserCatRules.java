package dimblend.experience.compat.tacz;

/**
 * TaCZ 激光瞄准器「逗猫棒」行为的纯规则与策略开关（Batch 0101）。
 *
 * <p>决策页 Q5（{@code laser_cat_trigger_feel}）可通过切换 {@link #REQUIRE_ADS} 与
 * {@link #CAT_SEARCH_RADIUS} 即时调整手感与感应范围。</p>
 */
public final class TaczLaserCatRules {

    /** 激光指向的最远距离（格）。 */
    public static final double MAX_POINT_DISTANCE = 32.0D;

    /** 猫追逐激光点的移动速度倍率。 */
    public static final double CHASE_SPEED = 1.25D;

    /** 判定猫已到达激光点的平方距离阈值（1.5 格）。 */
    public static final double ARRIVAL_DISTANCE_SQ = 2.25D;

    /** 猫已到达并坐下后，新光点与猫的距离必须大于该平方阈值（2.0 格）才重新起身追光。 */
    public static final double REENGAGE_CAT_DISTANCE_SQ = 4.0D;

    /** 猫已到达并坐下后，新光点相对原落点必须移动至少该平方距离（1.0 格）才重新起身追光。 */
    public static final double RETARGET_MOVE_SQ = 1.0D;

    /** 追光途中光点移动超过该平方距离（0.5 格）时立刻重算路径。 */
    public static final double REPATH_MOVE_SQ = 0.25D;

    /** 猫持续未被激光继续引导多少 tick 后视作逗猫结束并恢复原 AI / 坐姿。 */
    public static final long RESIT_IDLE_TICKS = 20L;

    /** 扫描节流间隔（tick）：每 4 tick（0.2s）更新一次射线与猫追光指令。 */
    public static final int SCAN_INTERVAL_TICKS = 4;

    /** 决策页 Q5 开关 1：是否要求右键举枪瞄准（ADS）才触发（默认 false = 主手持枪即触发）。 */
    public static volatile boolean REQUIRE_ADS = false;

    /** 决策页 Q5 开关 2：猫被吸引的感应半径（默认 16 格，备选 32 格）。 */
    public static volatile double CAT_SEARCH_RADIUS = 16.0D;

    private TaczLaserCatRules() {
    }

    /** 玩家是否满足触发激光逗猫棒的持枪/瞄准条件。 */
    public static boolean canTeaseWithGun(boolean alive, boolean spectator, boolean holdingGun,
            boolean hasLaserAttachment, boolean isAiming) {
        if (!alive || spectator || !holdingGun || !hasLaserAttachment) {
            return false;
        }
        return !REQUIRE_ADS || isAiming;
    }

    /** 猫是否够格响应激光点（存活、未移除、非 NoAI、未睡觉、未被拴绳）。 */
    public static boolean isCatEligible(boolean alive, boolean removed, boolean noAi,
            boolean sleeping, boolean leashed) {
        return alive && !removed && !noAi && !sleeping && !leashed;
    }

    /** 判断猫是否已经到达当前激光点。 */
    public static boolean hasArrived(double distanceToTargetSq) {
        return Double.isFinite(distanceToTargetSq) && distanceToTargetSq <= ARRIVAL_DISTANCE_SQ;
    }

    /**
     * 判断收到新激光落点时是否应当启动/续期追光目标：
     * <ul>
     *   <li>若猫此刻已经在落点到达半径内，不打断坐姿；</li>
     *   <li>若猫刚到达上一个落点并已稳坐，持续稳照同一处（落点位移 &lt; 1 格或距离猫 &le; 2 格）
     *       不会反复让猫起身再坐下，直到光点明显移动才再次起身追光。</li>
     * </ul>
     */
    public static boolean shouldArmPursuit(boolean alreadyArrived, double catToTargetSq,
            double targetToArrivedSq) {
        if (!Double.isFinite(catToTargetSq) || catToTargetSq <= ARRIVAL_DISTANCE_SQ) {
            return false;
        }
        if (alreadyArrived) {
            return catToTargetSq > REENGAGE_CAT_DISTANCE_SQ
                    && Double.isFinite(targetToArrivedSq)
                    && targetToArrivedSq >= RETARGET_MOVE_SQ;
        }
        return true;
    }

    /** 判断激光指令是否已超时失效（玩家已停照或时间回绕）。 */
    public static boolean isDirectiveExpired(long nowTick, long lastDirectedTick) {
        long idle = nowTick - lastDirectedTick;
        return idle < 0L || idle >= RESIT_IDLE_TICKS;
    }

    /** 仅当寻路真正建立（{@code moveTo} 返回 {@code true}）时才授予「逗猫棒」成就。 */
    public static boolean shouldAwardAchievement(boolean navigationStarted) {
        return navigationStarted;
    }

    /** 判断此前坐着的猫此刻是否应当重新坐下（到达光点，或激光停止引导超过宽限期）。 */
    public static boolean shouldRestoreSitting(boolean wasOrderedToSit, boolean tamed,
            double distanceToTargetSq, long nowTick, long lastDirectedTick, boolean navigationDone) {
        if (!wasOrderedToSit || !tamed) {
            return false;
        }
        if (hasArrived(distanceToTargetSq)) {
            return true;
        }
        long idle = nowTick - lastDirectedTick;
        return idle < 0L || idle >= RESIT_IDLE_TICKS || (navigationDone && idle >= SCAN_INTERVAL_TICKS * 2L);
    }

    /** 判断一条追光追踪记录是否已彻底过期并可从内存表清理。 */
    public static boolean shouldDropTracking(long nowTick, long lastDirectedTick, boolean goalRunning) {
        if (goalRunning) {
            return false;
        }
        long idle = nowTick - lastDirectedTick;
        return idle < 0L || idle >= RESIT_IDLE_TICKS * 2L;
    }
}
