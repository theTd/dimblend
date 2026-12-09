package dimblend.experience.exploration;

/**
 * 图腾保护的两条纯决策规则（不碰 Minecraft 类型，单测无需 bootstrap）：
 * <ul>
 *   <li>死亡时先从哪拿图腾：Curios {@code charm} 槽优先，其次 36 格主背包；</li>
 *   <li>消耗掉的图腾变成的粉末放进主背包哪一格，放不下时交给死亡掉落兜底。</li>
 * </ul>
 *
 * <p>这两条规则原本散落在 {@link BackpackTotemProtection#begin} 的循环里；抽出来是为了
 * 把「护符栏优先」「粉末绝不写回护符栏」钉成不依赖游戏运行时的单测。</p>
 */
public final class TotemProtectionRules {

    /** 一次受保护死亡从哪取图腾。 */
    public enum Source {
        /** Curios {@code charm} 槽：玩家刻意把图腾装进护符栏，语义上最优先。 */
        CHARM_SLOT,
        /** 36 格主背包（{@code inventory.items}）。 */
        MAIN_INVENTORY,
        /** 没有可用图腾：这次死亡不受保护。 */
        NONE
    }

    /** {@link #powderDestination} 的「主背包没有容量」返回值。 */
    public static final int NO_ROOM = -1;

    /** 护符栏优先、主背包兜底；两处都没有就不保护。 */
    public static Source chooseSource(boolean charmHasTotem, boolean inventoryHasTotem) {
        if (charmHasTotem) {
            return Source.CHARM_SLOT;
        }
        if (inventoryHasTotem) {
            return Source.MAIN_INVENTORY;
        }
        return Source.NONE;
    }

    /**
     * 主背包里的粉末落点：先叠进同物品的未满堆，再找空槽；都没有就返回
     * {@link #NO_ROOM}，由 {@link BackpackTotemProtection#collectOverflowPowder} 走死亡
     * 掉落捕获。Curios {@code charm} 槽永远不是候选——粉末不是 charm 物品。
     *
     * @param slotWithRemainingSpace {@code Inventory#getSlotWithRemainingSpace} 的结果，-1 表示没有
     * @param freeSlot               {@code Inventory#getFreeSlot} 的结果，-1 表示没有
     * @return 主背包槽位下标，或 {@link #NO_ROOM}
     */
    public static int powderDestination(int slotWithRemainingSpace, int freeSlot) {
        if (slotWithRemainingSpace >= 0) {
            return slotWithRemainingSpace;
        }
        if (freeSlot >= 0) {
            return freeSlot;
        }
        return NO_ROOM;
    }

    private TotemProtectionRules() {
    }
}
