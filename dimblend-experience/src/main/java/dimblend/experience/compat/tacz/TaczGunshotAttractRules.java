package dimblend.experience.compat.tacz;

/**
 * TaCZ 枪声引怪（批次 1219）的纯函数规则：半径换算、内圈锁定半径、节流/预算门控、
 * 目标抢占资格与每只怪的动作判定。全部是静态纯函数，单测直接打（不碰实体/世界）。
 *
 * <p>设计口径（来源：{@code tacz-neoforge-1.21.1-1.1.8-hotfix-r1} 的
 * {@code ModernKineticGunScriptAPI#shootOnce} 与 {@code SilenceModifier}）：</p>
 * <ul>
 *   <li>TaCZ 每发在 SERVER 侧 post {@code GunFireEvent}，但它的 3P 枪声只给半径内玩家发客户端包，
 *       全程不走 {@code level.playSound} 也不发 {@code GameEvent}，原版怪物（含监守者/幽匿传感器）
 *       完全听不到。本功能在服务端监听 {@code GunFireEvent}，按 TaCZ 的 {@code soundDistance}
 *       （默认 64，消音器约 16，受附件 modifier 影响）当「怪物听觉半径」主动驱动怪物 AI。</li>
 *   <li>半径夹到 [8, 96]：下限保证再小的消音距离也能被贴身怪物察觉，上限防超远附件把
 *       AABB 查询撑爆（TPS 护栏）。</li>
 *   <li>内圈 = min(半径 × 0.40, 24)：近到「有视线就直接锁目标」，外圈只「过去调查」。</li>
 *   <li>节流：同一射击者两次扫描至少间隔 {@link #SHOOTER_COOLDOWN_TICKS}（10 tick = 0.5 s，
 *       全自动 SMG 不会每秒扫 20 次）；全服每 tick 至多 {@link #MAX_SCANS_PER_TICK} 次实体查询；
 *       单次扫描最多处理最近的 {@link #MAX_MOBS_PER_SCAN} 只怪；
 *       {@code GameEvent.EXPLODE} 振动（监守者/幽匿传感器）每射击者每
 *       {@link #GAME_EVENT_COOLDOWN_TICKS}（20 tick）至多一次。</li>
 * </ul>
 */
public final class TaczGunshotAttractRules {

    /** TaCZ {@code GunConfig.DefaultGunFireSoundDistance.get()} 的默认值（tacz-common.toml 实测 64）。 */
    public static final double DEFAULT_SOUND_DISTANCE = 64.0D;
    /** 消音器生效且取不到 soundDistance 时的保守回落（TaCZ DefaultGunSilenceSoundDistance 默认 16）。 */
    public static final double SILENCED_FALLBACK_DISTANCE = 16.0D;
    public static final double MIN_ATTRACT_RADIUS = 8.0D;
    public static final double MAX_ATTRACT_RADIUS = 96.0D;
    /** 内圈锁定半径 = min(半径 × 0.40, 24)。 */
    public static final double INNER_AGGRO_RATIO = 0.40D;
    public static final double INNER_AGGRO_MAX_RADIUS = 24.0D;
    /** 同一射击者两次扫描之间的最少 tick 数（10 tick = 0.5 s）。 */
    public static final long SHOOTER_COOLDOWN_TICKS = 10L;
    /** 同一射击者两次 {@code GameEvent.EXPLODE} 振动之间的最少 tick 数。 */
    public static final long GAME_EVENT_COOLDOWN_TICKS = 20L;
    /** 全服每 tick 最多允许的实体扫描次数。 */
    public static final int MAX_SCANS_PER_TICK = 4;
    /** 单次扫描最多处理的怪数（按距离取最近）。 */
    public static final int MAX_MOBS_PER_SCAN = 16;
    /** 外圈「过去调查」的寻路速度倍率。 */
    public static final double INVESTIGATE_SPEED = 1.15D;

    /** 单只怪在本次枪声里应执行的动作。 */
    public enum Action {
        /** 不在半径内 / 跨坐标系 / 已被更近玩家锁住 / 已在追射击者：不动。 */
        SKIP,
        /** 外圈：无目标，寻路去声源调查。 */
        INVESTIGATE,
        /** 内圈且有视线：直接锁定射击者为目标。 */
        AGGRO
    }

    /** 把任意半径夹进 [MIN_ATTRACT_RADIUS, MAX_ATTRACT_RADIUS]；NaN 回落到下限。 */
    public static double clampRadius(double radius) {
        if (Double.isNaN(radius)) {
            return MIN_ATTRACT_RADIUS;
        }
        return Math.max(MIN_ATTRACT_RADIUS, Math.min(MAX_ATTRACT_RADIUS, radius));
    }

    /**
     * 实际听觉半径：{@code soundDistance > 0} 时用它（TaCZ 已把消音器折进这个数值），
     * 否则按是否消音回落到 {@link #SILENCED_FALLBACK_DISTANCE} / {@link #DEFAULT_SOUND_DISTANCE}，
     * 最后夹进 [8, 96]。
     */
    public static double resolveRadius(int soundDistance, boolean silenced) {
        if (soundDistance > 0) {
            return clampRadius(soundDistance);
        }
        return clampRadius(silenced ? SILENCED_FALLBACK_DISTANCE : DEFAULT_SOUND_DISTANCE);
    }

    /** 内圈锁定半径：{@code min(radius × 0.40, 24)}（radius 先过 {@link #clampRadius}）。 */
    public static double innerAggroRadius(double attractRadius) {
        return Math.min(clampRadius(attractRadius) * INNER_AGGRO_RATIO, INNER_AGGRO_MAX_RADIUS);
    }

    /** 同一射击者的扫描冷却是否已到（从未扫描过 / 距上次扫描 ≥ {@link #SHOOTER_COOLDOWN_TICKS}）。 */
    public static boolean isScanReady(long nowTick, long lastScanTick, boolean hasScanned) {
        return !hasScanned || nowTick - lastScanTick >= SHOOTER_COOLDOWN_TICKS;
    }

    /** 全服本 tick 的扫描预算门控（已用次数 &lt; {@link #MAX_SCANS_PER_TICK}）。 */
    public static boolean hasScanBudget(int scansThisTick) {
        return scansThisTick < MAX_SCANS_PER_TICK;
    }

    /** 同一射击者的 {@code GameEvent.EXPLODE} 振动是否已过冷却（从未派发 / 间隔 ≥ 20 tick）。 */
    public static boolean isGameEventReady(long nowTick, long lastGameEventTick, boolean hasFired) {
        return !hasFired || nowTick - lastGameEventTick >= GAME_EVENT_COOLDOWN_TICKS;
    }

    /**
     * 目标抢占资格：不抢「已经锁定了离它更近的存活玩家」的怪。
     *
     * <ul>
     *   <li>没有存活目标，或目标就是射击者自己 → 允许（后者由调用方按「已在追」跳过）；</li>
     *   <li>目标不是玩家（例如在打别的怪/铁傀儡）→ 允许；</li>
     *   <li>目标是玩家：只有当它离这只怪<b>不近于</b>射击者（{@code targetDistance >= shooterDistance}）
     *       才允许改锁射击者；更近的玩家正在被追时不许抢。</li>
     * </ul>
     */
    public static boolean mayOverrideTarget(boolean hasLivingTarget, boolean targetIsShooter,
            boolean targetIsPlayer, double targetDistance, double shooterDistance) {
        if (!hasLivingTarget || targetIsShooter) {
            return true;
        }
        if (!targetIsPlayer) {
            return true;
        }
        return targetDistance >= shooterDistance;
    }

    /**
     * 单只怪的最终动作判定（纯函数，调用方只负责把距离/视线/目标状态算好传进来）。
     *
     * @param distance        怪到「声源在怪自身坐标系里的位置」的距离（world 系怪对 world 投影点，
     *                        同子层级怪对 shooter.position()）——绝不跨坐标系量距离。
     * @param canAggro        是否允许直接锁定射击者：要求怪与射击者在同一坐标系（能可靠判视线、
     *                        {@code setTarget} 后寻路追得上）且该怪的 {@code setTarget} 有效
     *                        （猪灵/疣猪兽/僵尸疣猪兽/旋风人这类 brain 驱动怪只能调查）。
     *                        跨坐标系时不做 LOS/aggro，但怪仍可「去声源处调查」。
     * @param lineOfSight     怪能否看见射击者（跨坐标系时必须传 false）。
     */
    public static Action decideAction(double distance, double attractRadius, boolean canAggro,
            boolean lineOfSight, boolean hasLivingTarget, boolean targetIsShooter,
            boolean targetIsPlayer, double targetDistance) {
        if (!(distance <= attractRadius)) {
            return Action.SKIP;
        }
        if (targetIsShooter) {
            return Action.SKIP;
        }
        if (!mayOverrideTarget(hasLivingTarget, targetIsShooter, targetIsPlayer, targetDistance, distance)) {
            return Action.SKIP;
        }
        if (canAggro && distance <= innerAggroRadius(attractRadius) && lineOfSight) {
            return Action.AGGRO;
        }
        // 外圈（或不能 aggro 的怪）只引导「闲着的」怪去调查：已经在打别的目标的不被打断。
        if (hasLivingTarget) {
            return Action.SKIP;
        }
        return Action.INVESTIGATE;
    }

    /** 本次扫描实际处理的数量上限：{@code min(candidates, MAX_MOBS_PER_SCAN)}，负数按 0。 */
    public static int capMobCount(int candidates) {
        return Math.max(0, Math.min(candidates, MAX_MOBS_PER_SCAN));
    }

    private TaczGunshotAttractRules() {
    }
}