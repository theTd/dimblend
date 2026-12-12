package dimblend.blocks.compat.create.filter;

import javax.annotation.Nullable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * 只读清单的容器：<b>零槽位</b>的纯查看菜单。
 *
 * <p>为什么要有菜单：Create 的过滤器没有"只读查看"入口，而 2×9 网格 + 滚动的浏览体验必须是个
 * 容器屏（{@code AbstractContainerScreen} 才有 {@code renderBg} 与物品渲染）。这里不挂任何槽位，
 * 也就不存在"把清单里的东西拿出去"的可能；{@link #stillValid} 只要求主手还是这把绑定过的过滤器。</p>
 */
public class RecipeFilterMenu extends AbstractContainerMenu {

    private final ItemStack filterStack;
    @Nullable
    private final RecipeFilterData data;

    public RecipeFilterMenu(int containerId, Inventory inventory, ItemStack filterStack) {
        super(RecipeFilterItems.menuType(), containerId);
        this.filterStack = filterStack;
        this.data = filterStack.get(RecipeFilterItems.dataComponent());
    }

    public RecipeFilterMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, ItemStack.STREAM_CODEC.decode(buffer));
    }

    @Override
    public boolean stillValid(Player player) {
        return this.data != null
                && player.getMainHandItem().getItem() instanceof RecipeFilterItem
                && player.getMainHandItem().has(RecipeFilterItems.dataComponent());
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    public ItemStack filterStack() {
        return this.filterStack;
    }

    @Nullable
    public RecipeFilterData data() {
        return this.data;
    }
}
