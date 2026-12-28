package dimblend.experience.compat.create;

/**
 * 零转速动力方块放置守卫的纯规则（2026-12-28 用户需求）。
 *
 * <p>核心口径：玩家把一个"可传递应力的 Create/附属 动力方块"放到一个正在转动（或理论转速非零的过载）
 * 的外部网络上时，该方块放下去后立刻自毁掉落；单独放下的水车 / 手摇曲柄 / 创造马达 / 柴油机等
 * 自带产速的方块（周围没有已经在转的动力邻居）不在此列。</p>
 */
public final class KineticPlacementGuardRules {

    /** 守卫范围模式（玩家拍板锁定：全动力网方块，创造模式豁免）。 */
    public enum ScopeMode {
        /** 所有命名空间的动力方块（Create + 附属），仅拦「接入外部转动网络」，放行独立发电机。 */
        ALL_KINETICS_EXTERNAL_ONLY,
        /** 默认（锁定）：同 ALL，但创造模式玩家放置豁免（{@code player.isCreative()} 跳过破坏）。 */
        EXEMPT_CREATIVE,
        /** 只拦 {@code create:} 命名空间的方块（不碰附属模组动力学）。 */
        CREATE_ONLY
    }

    /** 当前生效的模式（玩家拍板锁定：创造模式豁免）。 */
    public static volatile ScopeMode ACTIVE_SCOPE_MODE = ScopeMode.EXEMPT_CREATIVE;

    public static final float SPEED_EPSILON = 1.0E-4F;

    /** 方块本身是否属于可传递应力的动力学方块（调用方传 {@code block instanceof IRotate || block instanceof KineticBlock}）。 */
    public static boolean isCandidateBlock(boolean isKineticBlock, String blockNamespace, ScopeMode mode) {
        if (!isKineticBlock) {
            return false;
        }
        if (mode == ScopeMode.CREATE_ONLY) {
            return "create".equals(blockNamespace);
        }
        return true;
    }

    /** 只有 EXEMPT_CREATIVE 模式才豁免创造玩家；其余模式创造照拦。 */
    public static boolean isCreativeExempt(boolean creative, ScopeMode mode) {
        return mode == ScopeMode.EXEMPT_CREATIVE && creative;
    }

    /**
     * 同格转换（扳手改轴/换型、外壳包覆、传动杆↔皮带等）不是"放置"：旧状态已经是动力学方块，
     * 或新旧是同一个方块时一律跳过，绝不误拆。
     */
    public static boolean isInPlaceConversion(boolean oldWasKinetic, boolean sameBlock) {
        return oldWasKinetic || sameBlock;
    }

    /** 速度或理论转速任一非零（过载网络 {@code getSpeed()} 会被压成 0，但 {@code getTheoreticalSpeed()} 仍非零）。 */
    public static boolean isRotating(float speed, float theoreticalSpeed) {
        return Math.abs(speed) > SPEED_EPSILON || Math.abs(theoreticalSpeed) > SPEED_EPSILON;
    }

    /**
     * 放置后第 2 个 tick 的判定：是否应该把该方块破坏掉落。
     *
     * @param creative          放置者是否创造模式
     * @param hadSpinningNeighbor 放置那一刻四邻是否已有非零转速（或非零理论转速）的动力学方块
     * @param speed             放置方块 BE 的 {@code getSpeed()}
     * @param theoreticalSpeed  放置方块 BE 的 {@code getTheoreticalSpeed()}
     * @param source            放置方块 BE 自身是否产速（{@code isSource()}）
     * @param hasSource         放置方块 BE 所在网络是否已有来源（{@code hasSource()}）
     * @param mode              范围模式
     */
    public static boolean shouldBreak(boolean creative, boolean hadSpinningNeighbor, float speed,
            float theoreticalSpeed, boolean source, boolean hasSource, ScopeMode mode) {
        if (isCreativeExempt(creative, mode)) {
            return false;
        }
        if (!isRotating(speed, theoreticalSpeed)) {
            return false;
        }
        if (hadSpinningNeighbor) {
            return true;
        }
        // 自己不是来源却从别处（非直接四邻，例如经齿轮/链/皮带两级间接）拿到了来源 → 视为接入外部转动网络
        return !source && hasSource;
    }

    private KineticPlacementGuardRules() {
    }
}