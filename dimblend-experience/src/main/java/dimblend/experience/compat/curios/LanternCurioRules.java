package dimblend.experience.compat.curios;

/**
 * 普通灯笼当 Curios 护符戴的<b>纯规则</b>：整叠不能塞、身上只能有一件。
 *
 * <p>这里刻意只比 {@code boolean} / {@code int} / {@code String}，不碰 {@code ItemStack}、
 * Curios API 与任何注册表——所以 {@code LanternCurioRulesTest} 可以在没有 Minecraft bootstrap、
 * 也没有 curios 的 JVM 里直接跑（本仓 {@code CreativeNvgRulesTest} 同一模式）。Curios 类型全部
 * 留在 {@link LanternCurioEvents} 里，那个类只在 {@code ModList.isLoaded("curios")} 成立时才被
 * 主控注册、也才被类加载。</p>
 *
 * <p>为什么"整叠拦截"是硬需求：Curios 的 charm 槽单格上限跟随物品的 {@code MAX_STACK_SIZE}（灯笼是 64），
 * 玩家拿一整叠右键/shift 塞进槽位时 Curios 会把 64 个写成一件 {@code count=64} 的护符，
 * 之后所有"是否戴着灯笼"的判定仍为真，但玩家实际上只占用一格就拿到了整叠的收益。
 * 事件层只挡"进槽"，不负责拆分——拆分只会让玩家少一次操作，不值得引入。</p>
 */
public final class LanternCurioRules {

    /** charm 槽的 Curios 槽位标识（{@code data/curios/tags/item/charm.json} 决定谁能进）。 */
    public static final String CHARM_SLOT = "charm";

    private LanternCurioRules() {
    }

    /**
     * 这一次"装进护符槽"的请求要不要拒绝。
     *
     * @param isLantern                待装物品是普通灯笼（{@code minecraft:lantern}，不含灵魂灯笼）
     * @param stackCount               待装物品栈的数量
     * @param alreadyEquippedElsewhere 佩戴者身上<b>别的</b>护符格已装备另一件普通灯笼
     *                                 （调用方保证"正在原地替换的那一格"已排除）
     */
    public static boolean blocksEquip(boolean isLantern, int stackCount, boolean alreadyEquippedElsewhere) {
        if (!isLantern) {
            return false;
        }
        return stackCount > 1 || alreadyEquippedElsewhere;
    }

    /**
     * 被检查的这一格是不是"正在原地替换"的那一格。
     *
     * <p>Curios 的装备判定发生在写入之前，此刻目标格还装着旧物品；若旧物品正好是另一件灯笼
     * （例如把普通灯笼换成同槽的另一件灯笼、或创造模式里 {@code slotContext.index()} 相同的改动），
     * 不排除这一格就会把"替换"误判成"戴第二个"，玩家永远换不掉。</p>
     */
    public static boolean isSameSlot(String wornIdentifier, int wornIndex,
                                     String candidateIdentifier, int candidateIndex) {
        return wornIdentifier != null && wornIdentifier.equals(candidateIdentifier) && wornIndex == candidateIndex;
    }
}
