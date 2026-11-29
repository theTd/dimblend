package dimblend.experience.exploration;

/**
 * 全局「按住空格才爬梯」口径（2026-11-25 LOCKED #1 {@code ladder_global}），
 * 以及「按住跳跃爬到顶端不再原地起跳」的锁存口径（2026-11-29）。
 *
 * <p>原版在 {@code LivingEntity#handleRelativeFrictionAndCalculateMovement} 里把
 * {@code (horizontalCollision || jumping) && (onClimbable() || 粉雪+皮革靴)} 合成一个条件，
 * 命中就把 {@code vec3.y} 抬到 0.2——于是玩家只要贴着梯子并触墙（甚至只是站着）就会自动上爬。
 * 新口径只对 {@code Player} 生效：梯子的上爬速度<b>只在按住跳跃键时</b>给，横向碰撞不再触发上爬；
 * 粉雪+皮革靴分支、以及非玩家生物（僵尸/灾厄村民的寻路爬梯）完全保持原版。</p>
 *
 * <p>实现上不重写整段条件，而是替换 {@code onClimbable()} 这一次取值：
 * 玩家未按跳跃时把它当 false，于是 {@code ||} 左半边失效、粉雪分支照旧生效——
 * 两套"攀爬"语义天然分离，也不会动 {@code handleOnClimbable()} 的 -0.15 下滑钳制。</p>
 *
 * <p><b>顶端锁存</b>：爬到顶、脚落到平台后 {@code jumping} 仍为 true，原版每 10 tick 会再触发
 * 一次地面跳（{@code jumpFromGround()}）。锁存三态：
 * {@link #shouldLatch} 置位 → {@link #suppressesTopJump} 压制 {@code jumpFromGround()}
 * → {@link #shouldClearLatch} 在松开跳跃键或入水时清零。绝不清 {@code jumping} 本身：
 * 爬升分支与游泳上浮都依赖它。</p>
 */
public final class LadderClimbRules {

    /** 原版上爬速度，保留常量便于对照与单测。 */
    public static final double CLIMB_UP_SPEED = 0.2D;

    /**
     * 攀爬位的实际取值。
     *
     * @param onClimbable 原版 {@code onClimbable()} 的结果
     * @param player      是否为玩家实例
     * @param jumping     是否按住跳跃键
     * @return 玩家必须按住跳跃才视为"可上爬"；非玩家一律沿用原值
     */
    public static boolean climbPositionActive(boolean onClimbable, boolean player, boolean jumping) {
        return player ? onClimbable && jumping : onClimbable;
    }

    /**
     * 是否给「顶端跳跃锁存」置位。
     *
     * <p>条件：玩家、客户端、确实在攀爬位、按住跳跃、且本 tick 真实速度在上升
     * （{@code deltaMovement.y > 0}）。用"上升"而不是"只要贴着梯子"是有意的：
     * 被天花板顶住或被方块挡住时 {@code deltaMovement.y} 会被撞成 0，
     * 这时不算"在爬"，不上锁，玩家仍能正常起跳。</p>
     *
     * @param player      是否为玩家实例
     * @param clientSide  是否客户端（锁存只在客户端有意义，见 {@code PlayerLadderClimbMixin}）
     * @param onClimbable 原版 {@code onClimbable()} 的结果
     * @param jumping     是否按住跳跃键
     * @param ascending   本 tick {@code deltaMovement.y} 是否大于 0
     */
    public static boolean shouldLatch(boolean player, boolean clientSide, boolean onClimbable,
                                     boolean jumping, boolean ascending) {
        return player && clientSide && onClimbable && jumping && ascending;
    }

    /**
     * 锁存是否该清零：松开跳跃键（{@code !jumping}）或已入水（游泳上浮要用 {@code jumping}，
     * 浅水站立的地面跳也必须恢复）。
     */
    public static boolean shouldClearLatch(boolean jumping, boolean inWater) {
        return !jumping || inWater;
    }

    /**
     * 是否压制本 tick 的 {@code jumpFromGround()}：玩家 + 按住跳跃 + 锁存置位。
     *
     * <p>只返回 true/false，<b>不修改</b> {@code jumping}；调用方（mixin）只负责跳过这一次跳跃。</p>
     */
    public static boolean suppressesTopJump(boolean player, boolean jumping, boolean latch) {
        return player && jumping && latch;
    }

    private LadderClimbRules() {
    }
}

