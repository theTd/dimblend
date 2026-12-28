package dimblend.experience.compat.create;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** 机械手的外部补货口径：手持达到 8 个就不再收货，低于 8 个时整批照收（可以一次超过 8）。 */
public final class DeployerRestockRules {

    public static final int EXTERNAL_RESTOCK_STOP_COUNT = 8;

    private DeployerRestockRules() {
    }

    public static boolean shouldRejectExternalInsert(int slot, int handSlot, int heldCount) {
        return slot == handSlot && heldCount >= EXTERNAL_RESTOCK_STOP_COUNT;
    }

    /**
     * 整包收货：要么全部进手持槽，要么一件都不动并返回 {@code false}（包裹留在原处）。
     *
     * <p>先把整包并成一叠再问一次、放一次，因此模拟与执行的结论必然一致。</p>
     *
     * @param deployer 机械手的物品接口；手持槽是最后一格，前面都是只出不进的溢出槽
     */
    public static boolean unpackAtomically(IItemHandler deployer, List<ItemStack> contents, boolean simulate) {
        ItemStack merged = ItemStack.EMPTY;
        for (ItemStack stack : contents) {
            if (stack.isEmpty()) {
                continue;
            }
            if (merged.isEmpty()) {
                merged = stack.copy();
            } else if (ItemStack.isSameItemSameComponents(merged, stack)) {
                merged.grow(stack.getCount());
            } else {
                return false;
            }
        }
        if (merged.isEmpty()) {
            return true;
        }
        // 过滤器、手持物品是否相同、堆叠上限与 8 个的停收线都由 insertItem（含补货 mixin）判定。
        int handSlot = deployer.getSlots() - 1;
        if (!deployer.insertItem(handSlot, merged.copy(), true).isEmpty()) {
            return false;
        }
        return simulate || deployer.insertItem(handSlot, merged, false).isEmpty();
    }
}
