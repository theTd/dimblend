package dimblend.experience.compat.hopper;

/**
 * 原版漏斗「禁止往漏斗里传」口径（2026-11-29）：<b>漏斗之间不能互相推送/抽取</b>，
 * 包括原版漏斗方块、所有 {@code HopperBlock} 子类、以及漏斗矿车。
 *
 * <p>为什么两个入口都要堵（{@code dimblend-dev} 取证：NeoForge 21.1.249 的
 * {@code HopperBlockEntity} 源码）：
 * <ol>
 *   <li><b>推</b>：{@code ejectItems} 第一句就是 {@code VanillaInventoryCodeHooks.insertHook}
 *       —— NeoForge 的能力钩子优先于 {@code Container} 路径。只拦 {@code getAttachedContainer}
 *       会漏，因为漏斗自身就暴露 {@code IItemHandler} 能力，在能力钩子里就已经搬完了。</li>
 *   <li><b>吸</b>：{@code suckInItems} 固定取<b>上方</b>那一格（{@code getLevelY() + 1.0}），
 *       与朝向无关；上下叠放时下方漏斗会把上方漏斗吸空。只拦推出等于没拦。</li>
 * </ol>
 * 两个入口都早退 {@code false} 之后，{@code tryMoveItems} 不会 {@code setCooldown}（那是
 * {@code flag} 为真才设），漏斗会每 tick 重试一次；这是一次方块状态查询 + 偶尔一次实体查询的
 * 廉价早退，可接受，也不要为此改冷却语义（4× 漏斗速度依赖 8/2 两个常量）。</p>
 *
 * <p>边界（保持原样，不受影响）：Create 溜槽/漏斗用自己的 {@code IItemHandler} 插入/提取，
 * 不经过这两个入口；第三方物流通过能力直接把物品塞进漏斗也不拦——我们只拦漏斗<b>自己</b>
 * 主动推/吸。空漏斗从上方捡地面的 {@code ItemEntity} 在上方不是漏斗时照旧。</p>
 */
public final class HopperTransferRules {

    /**
     * 该方向上的目标是否禁止传输。
     *
     * @param targetBlockIsHopper     目标方块是 {@code HopperBlock}（含原版与所有子类）
     * @param targetHasHopperMinecart 目标那一格有存活的漏斗矿车实体
     * @return 任一成立即禁止
     */
    public static boolean blocksTransfer(boolean targetBlockIsHopper, boolean targetHasHopperMinecart) {
        return targetBlockIsHopper || targetHasHopperMinecart;
    }

    /**
     * 推（{@code ejectItems}）是否应早退：朝向前方那一格是漏斗方块或漏斗矿车。
     */
    public static boolean blocksPush(boolean facingBlockIsHopper, boolean facingHasHopperMinecart) {
        return blocksTransfer(facingBlockIsHopper, facingHasHopperMinecart);
    }

    /**
     * 吸（{@code suckInItems}）是否应早退：正上方那一格是漏斗方块或漏斗矿车。
     *
     * <p>注意这对"上方不是漏斗"的情形必须返回 {@code false}：上方是箱子/溜槽/空气（地面散落物）
     * 时原版行为一点不改。</p>
     */
    public static boolean blocksSuck(boolean aboveBlockIsHopper, boolean aboveHasHopperMinecart) {
        return blocksTransfer(aboveBlockIsHopper, aboveHasHopperMinecart);
    }

    private HopperTransferRules() {
    }
}
