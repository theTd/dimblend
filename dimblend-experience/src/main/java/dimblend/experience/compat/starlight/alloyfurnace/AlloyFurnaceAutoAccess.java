package dimblend.experience.compat.starlight.alloyfurnace;

import net.minecraft.world.item.ItemStack;

/**
 * {@code AlloyFurnaceBlockEntity} mixin 暴露给公共逻辑 / 能力提供者 / 网络层的访问口。
 */
public interface AlloyFurnaceAutoAccess extends AlloyFurnaceAutoState.Furnace {

    boolean dimblend$isAutoMode();

    /** 自动模式下是否处于停机冷却（{@code stopped}）状态：BER 蓝焰与 UI 蓝色燃料条据此切换。 */
    boolean dimblend$isStopped();

    /** 停机时暂停的剩余燃烧 tick（同步到客户端用于蓝色燃料条与 BER 判定）。 */
    int dimblend$getPausedLitTicks();

    /** 停机时暂停的总燃烧 tick。 */
    int dimblend$getPausedTotalLitTicks();

    /** 单向开启自动模式；已开启返回 false。 */
    boolean dimblend$tryEnableAutoMode();

    ItemStack dimblend$getFilter(int grid);

    /** 拷贝 9 格幽灵过滤（每格要么空，要么单件）。 */
    ItemStack[] dimblend$copyFilters();

    void dimblend$setFilter(int grid, ItemStack stack);

    int dimblend$getRr();

    void dimblend$setRr(int value);

    void dimblend$markChanged();
}