package dimblend.experience.exploration;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;

/**
 * 床的物品判定（服务端与客户端共用）。
 *
 * <p>口径是 <b>{@link BlockItem} + {@link BedBlock} 的类继承</b>，不是
 * {@code minecraft:beds} 物品标签：标签只有原版 16 色床，{@code tf_dnv:mushroom_bed}
 * 这类第三方床虽然在 {@code minecraft:beds} <b>方块</b>标签里，物品标签却漏登记，
 * 用标签会把这些床静默漏掉。类继承对原版与第三方一视同仁，也没有"新加一个床就要
 * 记得补标签"的维护负担。</p>
 *
 * <p>放在 {@code exploration}（服务端可达的公共包）而不是 {@code client}：
 * 「获得任意床」成就由服务端背包扫描授予，服务端代码不得 import 客户端类。
 * 客户端的 {@code BedTooltips} 直接委托本类。</p>
 */
public final class BedItems {

    /** {@link BlockItem} 且其方块是 {@link BedBlock}；空栈与普通物品一律 false。 */
    public static boolean isBed(ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof BedBlock;
    }

    private BedItems() {
    }
}
