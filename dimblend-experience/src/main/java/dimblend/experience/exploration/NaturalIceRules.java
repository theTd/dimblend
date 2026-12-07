package dimblend.experience.exploration;

/**
 * 自然冰（{@code minecraft:ice}）的纯规则：任何玩家破坏都必须按原版几何条件放水，
 * 且永不产生冰物品。1.21.1 原版 {@code IceBlock#playerDestroy} 的唯一例外是
 * {@code PREVENTS_ICE_MELTING}（精准采集），它在 {@code return} 前跳过了放水段；
 * 本批次要求精准采集也放水，因此把放水判据单独抽出来，由 mixin 在 super 调用之后
 * 无条件执行一次。
 */
public final class NaturalIceRules {

    /**
     * 破坏后该格是否应变成水。
     *
     * <p>与 {@code IceBlock#playerDestroy} 的非精准采集分支逐字同口径：
     * 超热维度不放水（原版直接移除），否则下方方块有碰撞或为液体时放水；
     * 下方是空气/无碰撞方块时保持空气（悬空冰不会凭空造水）。</p>
     */
    public static boolean meltsIntoWater(boolean ultraWarm, boolean belowBlocksMotion, boolean belowLiquid) {
        return !ultraWarm && (belowBlocksMotion || belowLiquid);
    }

    private NaturalIceRules() {
    }
}
