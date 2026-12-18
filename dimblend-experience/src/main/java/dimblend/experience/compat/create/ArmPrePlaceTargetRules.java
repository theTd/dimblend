package dimblend.experience.compat.create;

import javax.annotation.Nullable;
import net.minecraft.world.item.ItemStack;

/**
 * Create 机械臂「预放置目标」修复（批次 1219，Layer B）的纯判定规则。
 *
 * <p>Create 6.0.10 客户端 {@code ArmInteractionPointHandler#tick()}（源码
 * {@code E:\misc\Create\...\ArmInteractionPointHandler.java:132-151}）这样刷新「手里拿着机械臂物品」
 * 的预放置目标列表：</p>
 * <pre>
 * ItemStack heldItemMainhand = player.getMainHandItem();
 * if (!AllBlocks.MECHANICAL_ARM.isIn(heldItemMainhand)) {
 *     currentItem = null;
 * } else {
 *     if (heldItemMainhand != currentItem) {   // &lt;-- 引用比较
 *         currentSelection.clear();            // 把已经右键选中的目标全清掉
 *         currentItem = heldItemMainhand;
 *     }
 *     drawOutlines(currentSelection);
 * }
 * </pre>
 *
 * <p>只要客户端背包槽被服务端回包重建（组件同步 / 数量变化 / 换槽回包等），
 * {@code getMainHandItem()} 返回的就是一个<b>新对象</b>：内容与上一 tick 完全相同，
 * 但 {@code !=} 成立 → {@code currentSelection.clear()} 每同步一次就清一次，表现为
 * 「机械臂的预放置目标莫名其妙没了」。{@link #isSameHeldArmStackCopy} 给出「同一份手持物的
 * 另一次拷贝」的判据：两者都非空、且 {@link ItemStack#isSameItemSameComponents} 为真。
 * 命中时调用方把 {@code currentItem} 换成新对象（不再清空选择）；只有真正换走（非机械臂）
 * 或换成组件不同的另一份物品时才允许清空。</p>
 */
public final class ArmPrePlaceTargetRules {

    /**
     * {@code held} 与 {@code current} 是不是「同一份手持机械臂物品的另一次拷贝」。
     *
     * <p>同一对象（{@code held == current}）返回 {@code false}：上游本来就不会清，无需介入；
     * 任一为 null/空返回 {@code false}（交给上游原逻辑处理「没拿机械臂」或首次持握）。</p>
     */
    public static boolean isSameHeldArmStackCopy(@Nullable ItemStack held, @Nullable ItemStack current) {
        if (held == null || current == null) {
            return false;
        }
        if (held.isEmpty() || current.isEmpty()) {
            return false;
        }
        if (held == current) {
            return false;
        }
        return ItemStack.isSameItemSameComponents(held, current);
    }

    private ArmPrePlaceTargetRules() {
    }
}